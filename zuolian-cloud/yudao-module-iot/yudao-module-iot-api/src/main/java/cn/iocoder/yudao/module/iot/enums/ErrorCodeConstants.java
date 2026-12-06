package cn.iocoder.yudao.module.iot.enums;

import cn.iocoder.yudao.framework.common.exception.ErrorCode;

/**
 * iot 错误码枚举类
 * <p>
 * iot 系统，使用 1-050-000-000 段
 */
public interface ErrorCodeConstants {

    // ========== 产品相关 1-050-001-000 ============
    ErrorCode PRODUCT_NOT_EXISTS = new ErrorCode(1_050_001_000, "产品不存在");
    ErrorCode PRODUCT_KEY_EXISTS = new ErrorCode(1_050_001_001, "产品标识已经存在");
    ErrorCode PRODUCT_STATUS_NOT_DELETE = new ErrorCode(1_050_001_002, "产品状是发布状态，不允许删除");
    ErrorCode PRODUCT_STATUS_NOT_ALLOW_THING_MODEL = new ErrorCode(1_050_001_003, "产品状是发布状态，不允许操作物模型");
    ErrorCode PRODUCT_DELETE_FAIL_HAS_DEVICE = new ErrorCode(1_050_001_004, "产品下存在设备，不允许删除");

    // ========== 产品物模型 1-050-002-000 ============
    ErrorCode THING_MODEL_NOT_EXISTS = new ErrorCode(1_050_002_000, "产品物模型不存在");
    ErrorCode THING_MODEL_EXISTS_BY_PRODUCT_KEY = new ErrorCode(1_050_002_001, "ProductKey 对应的产品物模型已存在");
    ErrorCode THING_MODEL_IDENTIFIER_EXISTS = new ErrorCode(1_050_002_002, "存在重复的功能标识符。");
    ErrorCode THING_MODEL_NAME_EXISTS = new ErrorCode(1_050_002_003, "存在重复的功能名称。");
    ErrorCode THING_MODEL_IDENTIFIER_INVALID = new ErrorCode(1_050_002_003, "产品物模型标识无效");

    // ========== 设备 1-050-003-000 ============
    ErrorCode DEVICE_NOT_EXISTS = new ErrorCode(1_050_003_000, "设备不存在");
    ErrorCode DEVICE_NAME_EXISTS = new ErrorCode(1_050_003_001, "设备名称在同一产品下必须唯一");
    ErrorCode DEVICE_GATEWAY_HAS_SUB = new ErrorCode(1_050_003_002, "网关设备存在已绑定的子设备，不允许删除");
    ErrorCode DEVICE_KEY_EXISTS = new ErrorCode(1_050_003_003, "设备标识已经存在");
    ErrorCode DEVICE_GATEWAY_NOT_EXISTS = new ErrorCode(1_050_003_004, "网关设备不存在");
    ErrorCode DEVICE_NOT_GATEWAY = new ErrorCode(1_050_003_005, "设备不是网关设备");
    ErrorCode DEVICE_IMPORT_LIST_IS_EMPTY = new ErrorCode(1_050_003_006, "导入设备数据不能为空！");
    ErrorCode DEVICE_DOWNSTREAM_FAILED_SERVER_ID_NULL = new ErrorCode(1_050_003_007, "下行设备消息失败，原因：设备未连接网关");
    ErrorCode DEVICE_SERIAL_NUMBER_EXISTS = new ErrorCode(1_050_003_008, "设备序列号已存在，序列号必须全局唯一");
    ErrorCode DEVICE_NOT_GATEWAY_SUB = new ErrorCode(1_050_003_009, "设备【{}/{}】不是网关子设备类型，无法绑定到网关");
    ErrorCode DEVICE_GATEWAY_BINDTO_EXISTS = new ErrorCode(1_050_003_010, "设备【{}/{}】已绑定到其他网关，请先解绑");
    // 拓扑管理相关错误码 1-050-003-100
    ErrorCode DEVICE_TOPO_PARAMS_INVALID = new ErrorCode(1_050_003_100, "拓扑管理参数无效");
    ErrorCode DEVICE_TOPO_SUB_DEVICE_USERNAME_INVALID = new ErrorCode(1_050_003_101, "子设备用户名格式无效");
    ErrorCode DEVICE_TOPO_SUB_DEVICE_AUTH_FAILED = new ErrorCode(1_050_003_102, "子设备认证失败");
    ErrorCode DEVICE_TOPO_SUB_NOT_BINDTO_GATEWAY = new ErrorCode(1_050_003_103, "子设备【{}/{}】未绑定到该网关");
    // 设备注册相关错误码 1-050-003-200
    ErrorCode DEVICE_SUB_REGISTER_PARAMS_INVALID = new ErrorCode(1_050_003_200, "子设备注册参数无效");
    ErrorCode DEVICE_SUB_REGISTER_PRODUCT_NOT_GATEWAY_SUB = new ErrorCode(1_050_003_201, "产品【{}】不是网关子设备类型");
    ErrorCode DEVICE_REGISTER_DISABLED = new ErrorCode(1_050_003_210, "该产品未开启动态注册功能");
    ErrorCode DEVICE_REGISTER_SECRET_INVALID = new ErrorCode(1_050_003_211, "产品密钥验证失败");
    ErrorCode DEVICE_REGISTER_ALREADY_EXISTS = new ErrorCode(1_050_003_212, "设备已存在，不允许重复注册");
    // 设备属性存储相关错误码 1-050-003-300
    ErrorCode DEVICE_PROPERTY_HISTORY_TIMES_INVALID = new ErrorCode(1_050_003_300, "设备属性历史的时间范围，必须包含开始、结束两个时间");
    ErrorCode DEVICE_PROPERTY_FIELD_NAME_INVALID = new ErrorCode(1_050_003_301, "属性标识符({}) 不合法，无法作为存储字段");
    ErrorCode DEVICE_PROPERTY_FIELD_NAME_RESERVED = new ErrorCode(1_050_003_302, "属性标识符({}) 与存储保留字段({}) 冲突");
    ErrorCode DEVICE_PROPERTY_FIELD_NAME_DUPLICATE = new ErrorCode(1_050_003_303, "属性标识符({}) 与({}) 的存储字段({}) 重复");

    // ========== 产品分类 1-050-004-000 ==========
    ErrorCode PRODUCT_CATEGORY_NOT_EXISTS = new ErrorCode(1_050_004_000, "产品分类不存在");

    // ========== 设备分组 1-050-005-000 ==========
    ErrorCode DEVICE_GROUP_NOT_EXISTS = new ErrorCode(1_050_005_000, "设备分组不存在");
    ErrorCode DEVICE_GROUP_DELETE_FAIL_DEVICE_EXISTS = new ErrorCode(1_050_005_001, "设备分组下存在设备，不允许删除");

    // ========== 设备 Modbus 配置 1-050-006-000 ==========
    ErrorCode DEVICE_MODBUS_CONFIG_NOT_EXISTS = new ErrorCode(1_050_006_000, "设备 Modbus 连接配置不存在");
    ErrorCode DEVICE_MODBUS_CONFIG_EXISTS = new ErrorCode(1_050_006_001, "设备 Modbus 连接配置已存在");

    // ========== 设备 Modbus 点位 1-050-007-000 ==========
    ErrorCode DEVICE_MODBUS_POINT_NOT_EXISTS = new ErrorCode(1_050_007_000, "设备 Modbus 点位配置不存在");
    ErrorCode DEVICE_MODBUS_POINT_EXISTS = new ErrorCode(1_050_007_001, "设备 Modbus 点位配置已存在");

    // ========== OTA 固件相关 1-050-008-000 ==========

    ErrorCode OTA_FIRMWARE_NOT_EXISTS = new ErrorCode(1_050_008_000, "固件信息不存在");
    ErrorCode OTA_FIRMWARE_PRODUCT_VERSION_DUPLICATE = new ErrorCode(1_050_008_001, "产品版本号重复");
    ErrorCode OTA_FIRMWARE_DELETE_FAIL_TASK_IN_PROGRESS = new ErrorCode(1_050_008_002,
            "删除 OTA 固件失败，原因：存在进行中的升级任务");

    // ========== OTA 升级任务相关 1-050-008-100 ==========

    ErrorCode OTA_TASK_NOT_EXISTS = new ErrorCode(1_050_008_100, "升级任务不存在");
    ErrorCode OTA_TASK_CREATE_FAIL_NAME_DUPLICATE = new ErrorCode(1_050_008_101, "创建 OTA 任务失败，原因：任务名称重复");
    ErrorCode OTA_TASK_CREATE_FAIL_DEVICE_FIRMWARE_EXISTS = new ErrorCode(1_050_008_102,
            "创建 OTA 任务失败，原因：设备({})已经是该固件版本");
    ErrorCode OTA_TASK_CREATE_FAIL_DEVICE_OTA_IN_PROCESS = new ErrorCode(1_050_008_102,
            "创建 OTA 任务失败，原因：设备({})已经在升级中...");
    ErrorCode OTA_TASK_CREATE_FAIL_DEVICE_EMPTY = new ErrorCode(1_050_008_103, "创建 OTA 任务失败，原因：没有可升级的设备");
    ErrorCode OTA_TASK_CANCEL_FAIL_STATUS_END = new ErrorCode(1_050_008_104, "取消 OTA 任务失败，原因：任务状态不是进行中");

    // ========== OTA 升级任务记录相关 1-050-008-200 ==========

    ErrorCode OTA_TASK_RECORD_NOT_EXISTS = new ErrorCode(1_050_008_200, "升级记录不存在");
    ErrorCode OTA_TASK_RECORD_CANCEL_FAIL_STATUS_ERROR = new ErrorCode(1_050_008_201, "取消 OTA 升级记录失败，原因：记录状态不是进行中");
    ErrorCode OTA_TASK_RECORD_UPDATE_PROGRESS_FAIL_NO_EXISTS = new ErrorCode(1_050_008_202, "更新 OTA 升级记录进度失败，原因：该设备没有进行中的升级记录");

    // ========== OTA Android 下载相关 1-050-008-300 ==========

    ErrorCode OTA_DOWNLOAD_TOKEN_INVALID = new ErrorCode(1_050_008_300, "OTA 下载令牌无效或已过期");
    ErrorCode OTA_DOWNLOAD_FIRMWARE_NOT_EXISTS = new ErrorCode(1_050_008_301, "OTA 固件不存在或已删除");

    // ========== OTA 设备管理相关 1-050-008-400 ==========

    ErrorCode OTA_DEVICE_PAGE_REQUIRE_PRODUCT = new ErrorCode(1_050_008_400,
            "查询 OTA 设备分页失败，原因：筛选升级状态时必须选择产品");
    ErrorCode OTA_DEVICE_FIRMWARE_PRODUCT_NOT_MATCH = new ErrorCode(1_050_008_401,
            "登记固件失败，原因：固件所属产品与设备所属产品不一致");
    ErrorCode OTA_DEVICE_FIRMWARE_IN_PROCESS = new ErrorCode(1_050_008_402,
            "登记固件失败，原因：设备存在进行中的升级任务，请先等待升级完成或取消任务");
    ErrorCode OTA_DEVICE_TRIGGER_CHECK_DISABLED = new ErrorCode(1_050_008_403,
            "触发 OTA 版本检查失败，原因：Android OTA 桥未启用（yudao.iot.ota.enabled）");

    // ========== IoT 数据流转规则 1-050-010-000 ==========
    ErrorCode DATA_RULE_NOT_EXISTS = new ErrorCode(1_050_010_000, "数据流转规则不存在");
    ErrorCode DATA_RULE_NAME_EXISTS = new ErrorCode(1_050_010_001, "数据流转规则名称已存在");

    // ========== IoT 数据流转目的 1-050-011-000 ==========
    ErrorCode DATA_SINK_NOT_EXISTS = new ErrorCode(1_050_011_000, "数据桥梁不存在");
    ErrorCode DATA_SINK_DELETE_FAIL_USED_BY_RULE = new ErrorCode(1_050_011_001, "数据流转目的正在被数据流转规则使用，无法删除");
    ErrorCode DATA_SINK_NAME_EXISTS = new ErrorCode(1_050_011_002, "数据流转目的名称已存在");

    // ========== IoT 场景联动 1-050-012-000 ==========
    ErrorCode RULE_SCENE_NOT_EXISTS = new ErrorCode(1_050_012_000, "场景联动不存在");

    // ========== IoT 告警配置 1-050-013-000 ==========
    ErrorCode ALERT_CONFIG_NOT_EXISTS = new ErrorCode(1_050_013_000, "IoT 告警配置不存在");
    ErrorCode ALERT_CONFIG_SMS_TEMPLATE_REQUIRED = new ErrorCode(1_050_013_001, "已选择短信接收方式，短信模板不能为空");
    ErrorCode ALERT_CONFIG_MAIL_TEMPLATE_REQUIRED = new ErrorCode(1_050_013_002, "已选择邮件接收方式，邮件模板不能为空");
    ErrorCode ALERT_CONFIG_NOTIFY_TEMPLATE_REQUIRED = new ErrorCode(1_050_013_003, "已选择站内信接收方式，站内信模板不能为空");

    // ========== IoT 告警记录 1-050-014-000 ==========
    ErrorCode ALERT_RECORD_NOT_EXISTS = new ErrorCode(1_050_014_000, "IoT 告警记录不存在");

    // ========== 维森感知设备 1-050-015-000 ==========
    ErrorCode WEISENSING_COMMAND_IN_PROGRESS = new ErrorCode(1_050_015_000,
            "命令下发失败，原因：同设备同命令已有未完结的记录");
    ErrorCode WEISENSING_OTA_IN_PROGRESS = new ErrorCode(1_050_015_001,
            "命令下发失败，原因：该设备 OTA 升级进行中");
    ErrorCode WEISENSING_FIRMWARE_NOT_ENABLED = new ErrorCode(1_050_015_002,
            "固件不存在或已停用");
    ErrorCode WEISENSING_OTA_SESSION_FINISHED = new ErrorCode(1_050_015_003,
            "升级会话已结束，无法取消");
    ErrorCode WEISENSING_DEVICE_SC_EXISTS = new ErrorCode(1_050_015_005, "维森设备 SC 编号已被其它设备占用");
    ErrorCode WEISENSING_DEVICE_NOT_EXISTS = new ErrorCode(1_050_015_006, "维森设备不存在");
    ErrorCode WEISENSING_DEVICE_SC_INVALID = new ErrorCode(1_050_015_007, "SC 编号格式非法（1~10 位数字）");
    ErrorCode WEISENSING_PRODUCT_TYPE_INVALID = new ErrorCode(1_050_015_008, "所选产品不是直连设备类型（deviceType=0；维森为私有 TCP 直连，非三方云中转）");
    ErrorCode WEISENSING_ALARM_NOT_EXISTS = new ErrorCode(1_050_015_009, "维森告警记录不存在");
    ErrorCode WEISENSING_FIRMWARE_NOT_EXISTS = new ErrorCode(1_050_015_010, "固件不存在");
    ErrorCode WEISENSING_FIRMWARE_REFERENCED = new ErrorCode(1_050_015_011, "固件被升级会话引用，无法删除");
    ErrorCode WEISENSING_OTA_SESSION_NOT_EXISTS = new ErrorCode(1_050_015_012, "OTA 升级会话不存在");
    ErrorCode WEISENSING_FIRMWARE_FILE_INVALID = new ErrorCode(1_050_015_004, 
            "固件文件无效（空文件/版本值越界/保存失败）");

    // ========== 云帆瑞达 FDV6-W 设备 1-050-016-000 ==========
    // [IOT-DEPLOY] 2026-11-14 additive 新段（参照维森 1-050-015），不影响既有错误码（IOT-18）。
    ErrorCode YUNFAN_DEVICE_IMEI_EXISTS = new ErrorCode(1_050_016_000, "云帆设备 IMEI 已被其它设备占用");
    ErrorCode YUNFAN_DEVICE_NOT_EXISTS = new ErrorCode(1_050_016_001, "云帆设备不存在");
    ErrorCode YUNFAN_DEVICE_IMEI_INVALID = new ErrorCode(1_050_016_002, "IMEI 格式非法");
    ErrorCode YUNFAN_PRODUCT_TYPE_INVALID = new ErrorCode(1_050_016_003, "所选产品不是云帆直连设备类型（deviceType=0 + 分类「云帆」）");
    ErrorCode YUNFAN_COMMAND_IN_PROGRESS = new ErrorCode(1_050_016_004, "命令下发失败，原因：该设备有命令执行中，请稍后");
    ErrorCode YUNFAN_COMMAND_NOT_EXISTS = new ErrorCode(1_050_016_005, "云帆命令记录不存在");
    ErrorCode YUNFAN_COMMAND_PARAM_INVALID = new ErrorCode(1_050_016_006, "命令参数非法（属性键或值域校验失败）");
    ErrorCode YUNFAN_DEVICE_OFFLINE = new ErrorCode(1_050_016_007, "设备离线，无法下发命令");
    ErrorCode YUNFAN_TEMPLATE_SYNC_INVALID = new ErrorCode(1_050_016_008, "物模型同步失败，原因：产品不是云帆直连设备类型（deviceType=0 + protocolType=yunfan）");

}
