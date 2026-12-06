package cn.iocoder.yudao.module.iot.service.thirdparty;

/** 供应商监测命令扩展点；不与 MQTT 订阅或定时刷新绑定。 */
public interface IotThirdPartyMonitoringClient {
    String adapterType();
    default void validateConfiguration() {}
    void execute(String action, String serialNo, String reportId) throws Exception;
}
