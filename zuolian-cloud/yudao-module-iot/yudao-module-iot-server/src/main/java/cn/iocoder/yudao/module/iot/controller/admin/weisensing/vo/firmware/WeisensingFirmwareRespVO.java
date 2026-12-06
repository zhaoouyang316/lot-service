package cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.firmware;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

@Schema(description = "管理后台 - 维森固件 Response VO（§8.4）")
@Data
public class WeisensingFirmwareRespVO {

    @Schema(description = "固件编号", example = "11")
    private Long id;

    @Schema(description = "协议版本原始值（VERIFIED 比对用）", example = "9827")
    private Integer versionRaw;

    @Schema(description = "版本展示值", example = "v2026.11.3")
    private String versionText;

    @Schema(description = "存储相对路径")
    private String filePath;

    @Schema(description = "文件字节数", example = "65536")
    private Integer fileSize;

    @Schema(description = "SHA-256（人工比对厂商清单）")
    private String sha256;

    @Schema(description = "每包字节数（厂商实测 2019）", example = "2019")
    private Integer packSize;

    @Schema(description = "总包数", example = "33")
    private Integer packNum;

    @Schema(description = "状态", example = "ENABLED")
    private String status;

    @Schema(description = "备注")
    private String remark;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;
}
