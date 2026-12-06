package cn.iocoder.yudao.module.iot.controller.admin.thirdparty.vo;

import jakarta.validation.constraints.*;

import lombok.Data;

@Data
public class IotThirdPartyConnectionSaveReqVO {
    private Long id;

    @NotBlank
    @Size(max = 100)
    private String name;

    @NotBlank private String adapterType;

    @NotBlank
    @Size(max = 512)
    private String brokerUri;

    @Size(max = 128)
    private String username;

    @lombok.ToString.Exclude
    @Size(max = 2048)
    private String password;

    // [IOT-DEPLOY] 2026-11-14 及时优（jsy）回调验签密钥（明文输入，加密落库）；中物云连接不使用。
    @lombok.ToString.Exclude
    @Size(max = 2048)
    private String callbackSecret;

    @NotBlank
    @Size(max = 8000)
    private String deviceIds;

    @NotNull
    @Min(0)
    @Max(1)
    private Integer status;

    @Size(max = 500)
    private String remark;
}
