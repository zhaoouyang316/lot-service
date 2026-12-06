package cn.iocoder.yudao.module.iot.controller.admin.device.vo.property;
import lombok.Data;
@Data
public class IotThirdPartyHistoryPointVO {
    private Long updateTime;
    private Object value;
    private Double minValue;
    private Double maxValue;
    private Long sampleCount;
}
