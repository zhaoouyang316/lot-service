package cn.iocoder.yudao.module.iot.controller.admin.device.vo.property;
import lombok.Data;
import lombok.EqualsAndHashCode;
import jakarta.validation.constraints.*;
@Data
@EqualsAndHashCode(callSuper = true)
public class IotThirdPartyHistoryReqVO extends IotDevicePropertyHistoryListReqVO {
    @Pattern(regexp="chart|list") private String mode = "chart";
    @Min(1) @Max(100000) private int pageNo = 1;
    @Min(1) @Max(200) private int pageSize = 100;
    // 由服务端计算，客户端不能影响最终窗口及偏移。
    private int intervalSeconds;
    private int offset;
}
