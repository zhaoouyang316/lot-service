package cn.iocoder.yudao.module.iot.dal.dataobject.thirdparty;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;

import com.baomidou.mybatisplus.annotation.*;

import lombok.Data;

/**
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone
 * 及时优（JSY）订阅 scope 映射（设计稿 §6.4）：device_id × event_type → 对方 scope_id。
 * 表结构在 P1 增量脚本 sql/mysql/20261114_iot_jsy.sql 已创建（iot_jsy_scope）。
 * 状态语义：本地行存在 = 我方已登记该设备订阅意图；scope_id 为对方侧标识，scope/remove 需要。
 * 幂等：uk_device_event(device_id, event_type, deleted) 唯一键兜底重复登记。
 * 验证：JsySubscriptionSyncService 对账逻辑单测 + P2 联调（subscription/list 比对）。
 */
@Data
@TableName("iot_jsy_scope")
public class IotJsyScopeDO extends TenantBaseDO {
    @TableId(type = IdType.AUTO)
    private Long id;

    /** iot_device.id（三方设备，deviceType=3）。 */
    private Long deviceId;
    /** iot_third_party_connection.id（adapterType=jsy）。 */
    private Long connectionId;
    /** 及时优 scope id（来自 subscription/list 响应；scope/remove 需要）。 */
    private Long scopeId;
    /** TRAINING / BP_HR。 */
    private String eventType;
}
