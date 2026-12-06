package cn.iocoder.yudao.module.iot.dal.clickhouse;

import cn.hutool.core.date.LocalDateTimeUtil;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.iot.controller.admin.device.vo.property.*;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.thingmodel.IotThingModelDO;
import cn.iocoder.yudao.module.iot.dal.storage.IotDevicePropertyDAO;
import cn.iocoder.yudao.module.iot.framework.clickhouse.ClickHouseJdbc;
import cn.iocoder.yudao.module.iot.framework.storage.core.util.IotStorageFieldUtils;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;
import java.util.*;

/** Long-format property table: sparse updates do not erase other measurements at the same millisecond. */
@Repository
@ConditionalOnProperty(prefix="yudao.iot.storage",name="type",havingValue="clickhouse")
public class IotDevicePropertyClickHouseDAO implements IotDevicePropertyDAO {
    private final ClickHouseJdbc client;
    public IotDevicePropertyClickHouseDAO(ClickHouseJdbc client) {this.client=client;}
    @Override public void initialize() {client.verifyServer();}
    public static String table(Long productId) {
        if(productId==null || productId<=0) {throw new IllegalArgumentException("需要有效产品编号");}
        return "iot_product_property_"+productId;
    }
    @Override public void defineProductPropertyTable(Long productId,List<IotThingModelDO> models) {
        String table=table(productId);
        IotStorageFieldUtils.validatePropertyIdentifiers(models.stream().map(IotThingModelDO::getIdentifier).toList());
        if(models.isEmpty()) {return;}
        client.template().execute("CREATE TABLE IF NOT EXISTS "+table+" (ts Int64,device_id Int64,identifier String,"
                +"report_time Nullable(Int64),value_json String) ENGINE=ReplacingMergeTree() "
                +"PARTITION BY intDiv(ts,2592000000) ORDER BY (device_id,ts,identifier)");
        client.verifyTable(table,"device_id,ts,identifier",Map.of("ts","Int64","device_id","Int64", "identifier","String",
                "report_time","Nullable(Int64)","value_json","String"));
    }
    @Override public void deleteProductPropertyTable(Long productId) {client.template().execute("DROP TABLE IF EXISTS "+table(productId));}
    @Override public void insert(IotDeviceDO device,Map<String,Object> properties,Long ts,Long reportTime) {
        Objects.requireNonNull(device.getId(),"设备编号不能为空");Objects.requireNonNull(ts,"存储时间不能为空");
        IotStorageFieldUtils.validatePropertyIdentifiers(properties.keySet());
        var rows=new ArrayList<Object[]>();
        properties.forEach((key,value)->{
            if(value!=null) {rows.add(new Object[]{ts,device.getId(),IotStorageFieldUtils.buildFieldName(key),reportTime,JsonUtils.toJsonString(value)});}
        });
        if(rows.isEmpty()) {return;}
        client.template().batchUpdate("INSERT INTO "+table(device.getProductId())+" (ts,device_id,identifier,report_time,value_json) VALUES (?,?,?,?,?)",rows);
    }
    @Override public List<IotDevicePropertyRespVO> selectHistoryList(Long productId,IotDevicePropertyHistoryListReqVO req) {
        IotStorageFieldUtils.validatePropertyIdentifiers(List.of(req.getIdentifier()));
        try {
            return client.template().query("SELECT ts,value_json FROM "+table(productId)
                            +" FINAL WHERE device_id=? AND identifier=? AND ts>=? AND ts<=? ORDER BY ts DESC",
                    (row,index)->new IotDevicePropertyRespVO().setIdentifier(req.getIdentifier()).setUpdateTime(row.getLong("ts"))
                            .setValue(JsonUtils.parseObject(row.getString("value_json"),Object.class)),
                    req.getDeviceId(),IotStorageFieldUtils.buildFieldName(req.getIdentifier()),
                    LocalDateTimeUtil.toEpochMilli(req.getTimes()[0]),LocalDateTimeUtil.toEpochMilli(req.getTimes()[1]));
        } catch(RuntimeException ex) {if(ClickHouseJdbc.isMissingTable(ex)){return Collections.emptyList();}throw ex;}
    }
}
