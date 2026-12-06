package cn.iocoder.yudao.module.iot.dal.dataobject.thirdparty;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;

import com.baomidou.mybatisplus.annotation.*;

import lombok.Data;

@Data
@TableName("iot_third_party_connection")
public class IotThirdPartyConnectionDO extends TenantBaseDO {
    @TableId(type = IdType.AUTO)
    private Long id;

    private String name;
    private String adapterType;
    private String brokerUri;
    private String username;
    @lombok.ToString.Exclude private String passwordEncrypted;
    private String deviceIds;
    private Integer status;
    private String templateVersion;
    private String remark;
    // [IOT-DEPLOY] 2026-11-14 及时优（jsy）扩展：回调验签密钥（加密）+ 订阅 ID（P2）。
    // baseUrl 复用 brokerUri 列（语义映射）；中物云连接这两列为 NULL，既有行为不变（IOT-18）。
    @lombok.ToString.Exclude private String callbackSecretEncrypted;
    private Long subscriptionId;
}
