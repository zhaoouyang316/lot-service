package cn.iocoder.yudao.module.iot.service.thirdparty;

import java.time.Instant;
import java.util.*;

/**
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone.
 * 纯状态计算；状态由调用方从共享Redis读取，不依赖浏览器计时或本机内存。
 * 无副作用，不下发监测命令、不发送通知、不把超时当作物理断电结论。
 */
public final class IotThirdPartyCommunicationPolicy {
    private IotThirdPartyCommunicationPolicy() {}
    public static Map<String,String> evaluate(Map<String,String> task, Map<String,String> telemetry, long now) {
        var out=new LinkedHashMap<String,String>();
        String status=task.getOrDefault("status","idle");
        if (!"monitoring".equals(status)) {
            boolean uncertain=Set.of("starting","stopping","unknown").contains(status);
            out.put("communicationLevel",uncertain?"unknown":"inactive");
            out.put("communicationLabel",uncertain?"监测结果待确认":"未处于监测期");
            return out;
        }
        long start=parse(task.getOrDefault("startedAt",task.get("updatedAt")));
        long received=parse(telemetry.get("receivedAt"));
        boolean current=task.get("reportId")!=null && task.get("reportId").equals(telemetry.get("reportId")) && received>0 && received>=start;
        if (start<=0) {
            out.put("communicationLevel","unknown");out.put("communicationLabel","缺少本轮开始时间");return out;
        }
        long baseline=current?Math.max(start,received):start;
        long seconds=Math.max(0,now-baseline)/1000;
        String level=seconds>=60?"timeout":seconds>=30?"abnormal":seconds>=10?"delayed":current?"normal":"waiting";
        String label=switch(level) {case "timeout"->"通信超时";case "abnormal"->"通信异常";case "delayed"->"数据延迟";case "normal"->"通信正常";default->"等待首条数据";};
        out.put("communicationLevel",level);out.put("communicationLabel",label);out.put("communicationGapSeconds",Long.toString(seconds));
        if(current) out.put("lastTelemetryAt",telemetry.get("receivedAt"));
        return out;
    }
    private static long parse(String value) {try{return value==null?0:Instant.parse(value).toEpochMilli();}catch(Exception e){return 0;}}
}
