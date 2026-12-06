package cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.command;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDateTime;

import static cn.iocoder.yudao.framework.common.util.date.DateUtils.FORMAT_YEAR_MONTH_DAY_HOUR_MINUTE_SECOND;

@Schema(description = "管理后台 - 维森远程命令日志分页 Request VO（§8.2）")
@Data
@EqualsAndHashCode(callSuper = true)
public class WeisensingCommandPageReqVO extends PageParam {

    @Schema(description = "设备编号", example = "5")
    private Long deviceId;

    @Schema(description = "命令码十进制（如 106=0x6A）", example = "106")
    private Integer command;

    @Schema(description = "状态：PENDING/SENT/ACKED/TIMEOUT/FAILED", example = "SENT")
    private String status;

    @Schema(description = "创建时间范围")
    @DateTimeFormat(pattern = FORMAT_YEAR_MONTH_DAY_HOUR_MINUTE_SECOND)
    private LocalDateTime[] createTime;
}
