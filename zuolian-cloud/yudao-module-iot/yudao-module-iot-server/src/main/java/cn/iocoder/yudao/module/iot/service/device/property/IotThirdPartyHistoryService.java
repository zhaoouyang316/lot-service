package cn.iocoder.yudao.module.iot.service.device.property;
import cn.hutool.core.lang.Assert;
import cn.iocoder.yudao.module.iot.controller.admin.device.vo.property.*;
import cn.iocoder.yudao.module.iot.dal.storage.IotDevicePropertyDAO;
import cn.iocoder.yudao.module.iot.framework.storage.core.util.IotStorageFieldUtils;
import cn.iocoder.yudao.module.iot.service.device.IotDeviceService;
import cn.iocoder.yudao.module.iot.service.thingmodel.IotThingModelService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import java.time.Duration;
import java.util.*;
/** [IOT-DEPLOY] IoT所属只读查询，集成/独立共用仓储；不更改原history-list和采集。 */
@Service
public class IotThirdPartyHistoryService {
    @Resource private IotDeviceService deviceService;
    @Resource private IotThingModelService thingModelService;
    @Resource private IotDevicePropertyDAO dao;
    public Map<String,Object> query(IotThirdPartyHistoryReqVO req) {
        var device = deviceService.getDevice(req.getDeviceId());
        Assert.isTrue(device != null && Integer.valueOf(3).equals(device.getDeviceType()), "仅支持三方设备历史查询");
        var times=req.getTimes();
        Assert.isTrue(times!=null && times.length==2 && times[0]!=null && times[1]!=null, "请选择完整时间范围");
        long seconds=Duration.between(times[0],times[1]).getSeconds();
        Assert.isTrue(seconds>=0 && seconds<=31L*86400, "查询范围须在31天以内");
        Assert.isTrue(IotStorageFieldUtils.isPropertyFieldName(req.getIdentifier()), "无效属性标识符");
        Assert.isTrue("chart".equals(req.getMode()) || "list".equals(req.getMode()), "无效查询模式");
        Assert.isTrue(req.getPageNo()>0 && req.getPageNo()<=100000 && req.getPageSize()>0 && req.getPageSize()<=200, "分页参数无效");
        if ("chart".equals(req.getMode())) {
            boolean numeric=thingModelService.getThingModelListByProductIdAndType(device.getProductId(),1).stream().anyMatch(m ->
                req.getIdentifier().equals(m.getIdentifier()) && m.getProperty()!=null &&
                Set.of("int","float","double").contains(m.getProperty().getDataType()));
            Assert.isTrue(numeric,"仅数值属性支持聚合图表");
        }
        req.setIntervalSeconds(interval(seconds));
        req.setOffset((req.getPageNo()-1)*req.getPageSize());
        var rows=new ArrayList<>(dao.selectThirdPartyHistory(device.getProductId(),req));
        boolean hasMore="list".equals(req.getMode()) && rows.size()>req.getPageSize();
        if(hasMore) rows.remove(rows.size()-1);
        return Map.of("list",rows,"hasMore",hasMore,"intervalSeconds",req.getIntervalSeconds(),"aggregated","chart".equals(req.getMode()));
    }
    static int interval(long seconds) { return (int)Math.max(60,Math.ceil((seconds+1)/2000.0)); }
}
