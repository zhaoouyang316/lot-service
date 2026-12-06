package cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.device;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 管理后台 - 云帆设备分页 Request VO（镜像维森 WeisensingDevicePageReqVO）。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone。
 * 分页按分类「云帆」产品过滤（deviceType=0 含维森/标准直连设备，避免混入，见 05 §1.2）。
 */
@Schema(description = "管理后台 - 云帆设备分页 Request VO")
@Data
@EqualsAndHashCode(callSuper = true)
public class YunfanDevicePageReqVO extends PageParam {

    @Schema(description = "设备名称，模糊匹配", example = "张爷爷跌倒探测器")
    private String deviceName;

    @Schema(description = "IMEI，模糊匹配", example = "860000000000001")
    private String imei;
}