package cn.iocoder.yudao.module.iot.dal.clickhouse;

import cn.iocoder.yudao.framework.common.pojo.*;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.iot.controller.admin.device.vo.message.IotDeviceMessagePageReqVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceMessageDO;
import cn.iocoder.yudao.module.iot.dal.storage.IotDeviceMessageDAO;
import cn.iocoder.yudao.module.iot.framework.clickhouse.ClickHouseJdbc;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;
import java.util.*;

@Repository
@ConditionalOnProperty(prefix="yudao.iot.storage",name="type",havingValue="clickhouse")
public class IotDeviceMessageClickHouseDAO implements IotDeviceMessageDAO {
    public static final String TABLE="iot_device_message";
    private final ClickHouseJdbc client;
    public IotDeviceMessageClickHouseDAO(ClickHouseJdbc client) {this.client=client;}
    @Override public void initialize() {
        client.verifyServer();
        client.template().execute("CREATE TABLE IF NOT EXISTS "+TABLE+" (ts Int64,device_id Int64,id String,"
                +"upstream Nullable(Int8),reply Nullable(Int8),method Nullable(String),identifier Nullable(String),"
                +"request_id Nullable(String),payload_json String) ENGINE=ReplacingMergeTree() "
                +"PARTITION BY intDiv(ts,2592000000) ORDER BY (device_id,ts,id)");
        client.verifyTable(TABLE,"device_id,ts,id",Map.of("ts","Int64","device_id","Int64","id","String",
                "upstream","Nullable(Int8)","reply","Nullable(Int8)","method","Nullable(String)","identifier","Nullable(String)",
                "request_id","Nullable(String)","payload_json","String"));
    }
    @Override public void insert(IotDeviceMessageDO message) {
        Objects.requireNonNull(message.getDeviceId(),"设备编号不能为空");Objects.requireNonNull(message.getTs(),"消息ts不能为空");
        if(message.getId()==null || message.getId().isEmpty()) {throw new IllegalArgumentException("消息id不能为空");}
        client.template().update("INSERT INTO "+TABLE+" (ts,device_id,id,upstream,reply,method,identifier,request_id,payload_json) VALUES (?,?,?,?,?,?,?,?,?)",
                message.getTs(),message.getDeviceId(),message.getId(),bool(message.getUpstream()),bool(message.getReply()),
                message.getMethod(),message.getIdentifier(),message.getRequestId(),JsonUtils.toJsonString(message));
    }
    private static Integer bool(Boolean value) {return value==null?null:(value?1:0);}
    private static void filter(StringBuilder sql,List<Object> args,String field,Object value) {
        if(value!=null && (!(value instanceof String) || !((String)value).isEmpty())) {sql.append(" AND ").append(field).append("=?");args.add(value);}
    }
    @Override public PageResult<IotDeviceMessageDO> selectPage(IotDeviceMessagePageReqVO req) {
        Objects.requireNonNull(req.getDeviceId(),"设备编号不能为空");
        var where=new StringBuilder(" WHERE device_id=?");var args=new ArrayList<Object>();args.add(req.getDeviceId());
        filter(where,args,"method",req.getMethod());filter(where,args,"upstream",bool(req.getUpstream()));
        filter(where,args,"reply",bool(req.getReply()));filter(where,args,"identifier",req.getIdentifier());
        try {
            Long total=client.template().queryForObject("SELECT count() FROM "+TABLE+" FINAL"+where,Long.class,args.toArray());
            if(total==null || total==0) {return PageResult.empty();}
            String sql="SELECT payload_json FROM "+TABLE+" FINAL"+where+" ORDER BY ts DESC,id DESC";
            if(req.getPageSize()!=PageParam.PAGE_SIZE_NONE) {
                if(req.getPageNo()<1 || req.getPageSize()<1) {throw new IllegalArgumentException("分页参数不合法");}
                sql+=" LIMIT ? OFFSET ?";args.add(req.getPageSize());args.add(((long)req.getPageNo()-1)*req.getPageSize());
            }
            return new PageResult<>(read(sql,args),total);
        } catch(RuntimeException ex) {if(ClickHouseJdbc.isMissingTable(ex)){return PageResult.empty();}throw ex;}
    }
    private List<IotDeviceMessageDO> read(String sql,List<Object> args) {
        return client.template().query(sql,(row,index)->JsonUtils.parseObject(row.getString("payload_json"),IotDeviceMessageDO.class),args.toArray());
    }
    @Override public List<IotDeviceMessageDO> selectListByRequestIdsAndReply(Long deviceId,Collection<String> requestIds,Boolean reply) {
        Objects.requireNonNull(deviceId,"设备编号不能为空");
        if(reply==null || requestIds==null) {return Collections.emptyList();}
        var ids=requestIds.stream().filter(Objects::nonNull).distinct().toList();
        if(ids.isEmpty()){return Collections.emptyList();}
        var args=new ArrayList<Object>();args.add(deviceId);args.add(bool(reply));args.addAll(ids);
        return read("SELECT payload_json FROM "+TABLE+" FINAL WHERE device_id=? AND reply=? AND request_id IN ("
                +String.join(",",Collections.nCopies(ids.size(),"?"))+") ORDER BY ts DESC,id DESC",args);
    }
    @Override public Long selectCountByCreateTime(Long createTime) {
        String sql="SELECT count() FROM "+TABLE+" FINAL";
        return createTime==null?client.template().queryForObject(sql,Long.class)
                :client.template().queryForObject(sql+" WHERE ts>=?",Long.class,createTime);
    }
    @Override public List<Map<String,Object>> selectDeviceMessageCountGroupByDate(Long startTime,Long endTime) {
        String sql="SELECT intDiv(ts,3600000)*3600000 AS time,countIf(upstream=1) AS upstream_count,"
                +"countIf(upstream=0) AS downstream_count FROM "+TABLE+" FINAL WHERE 1=1";
        var args=new ArrayList<Object>();
        if(startTime!=null){sql+=" AND ts>=?";args.add(startTime);}
        if(endTime!=null){sql+=" AND ts<=?";args.add(endTime);}
        sql+=" GROUP BY time ORDER BY time";
        return client.template().query(sql,(row,index)->IotDeviceMessageDAO.buildMessageCount(row.getLong("time"),
                row.getLong("upstream_count"),row.getLong("downstream_count")),args.toArray());
    }
}
