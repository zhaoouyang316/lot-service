package cn.iocoder.yudao.module.iot.core.thirdparty;

import java.util.*;

/**
 * 三方产品分类与物模型模板。新增分类/修改字段仅在此集中维护，已有产品升级需校验并同步时序表。
 * <p>
 * 模板选择方式：产品在「同步物模型」中手动选择，并落库到 iot_product.third_party_model_template（见 {@link #forKey(String)}）；
 * 该字段为空时回退按产品分类名匹配（见 {@link #forCategory(String)}），保证已有产品采集不中断。
 */
public enum IotThirdPartyModelTemplateEnum {
    HEALTH_ASSESSMENT_PAD("健康评估垫", "health-assessment-pad-v2", List.of(
            numeric("heartRate", "心率", "bpm", "次每分", "2147483647"),
            numeric("breathRate", "呼吸频率", "次/分", "次每分", "2147483647"),
            numeric("bodyMontion", "体动（供应商原始值）", "", "", "2147483647"),
            text("reportId", "检测报告号", 31), text("sourceTimestamp", "来源采集时间", 20))),

    // 2026-10-30 612219200275：本轮15条非retained VITAL_DATA均只有下列三个测量字段；其余能力待实测扩展。
    SMART_SLEEP_MONITOR("智能睡测仪", "smart-sleep-monitor-v1", List.of(
            numeric("heartRate", "心率", "bpm", "次每分", "2147483647"),
            numeric("breathRate", "呼吸频率", "次/分", "次每分", "2147483647"),
            numeric("bodyMontion", "体动（供应商原始值）", "", "", "2147483647"),
            text("reportId", "检测报告号", 31), text("sourceTimestamp", "来源采集时间", 20))),

    // [IOT-DEPLOY] 2026-11-14 及时优健康设备（Q2 定案方案 A：单产品单模板，训练+血压心率字段并集，按 eventType 投影自然缺省）。
    // 纯新增枚举项，不影响既有两个模板（IOT-18）；字段来源 [[线上文档]] v1.1 §5/§7.4。
    // 2026-11-24 模拟验收缺陷修正：duration/state 归一化后撞 TDengine 保留字（CREATE STABLE syntax error），
    // 标识符改为 trainDuration/trainState（JsyIotAdapter 同步映射，供应商字段名不变）；其余字段无冲突。
    JSY_HEALTH_DEVICE("及时优健康设备", "jsy-health-device-v1", List.of(
            numeric("pressure", "训练压力", "", "", "2147483647"),
            numeric("trainDuration", "训练时长", "min", "分钟", "2147483647"),
            text("mode", "训练模式", 64),
            text("program", "训练方案", 64),
            text("trainState", "训练状态", 16),
            text("startTime", "训练开始时间", 32),
            text("endTime", "训练结束时间", 32),
            numeric("sbpLeft", "左臂收缩压", "mmHg", "毫米汞柱", "2147483647"),
            numeric("dbpLeft", "左臂舒张压", "mmHg", "毫米汞柱", "2147483647"),
            numeric("sbpRight", "右臂收缩压", "mmHg", "毫米汞柱", "2147483647"),
            numeric("dbpRight", "右臂舒张压", "mmHg", "毫米汞柱", "2147483647"),
            numeric("heartRate", "心率", "bpm", "次每分", "2147483647"),
            text("measureTime", "测量时间", 32),
            numeric("uploadMethod", "上报方式（1=WiFi/2=蓝牙）", "", "", "2147483647"),
            text("recordId", "记录ID", 31), text("sourceTimestamp", "来源采集时间", 20))),

    // [IOT-DEPLOY] 2026-11-14 云帆瑞达 FDV6-W 人体跌倒探测器（方案②：deviceType=0+分类「云帆」+protocolType=yunfan）。
    // 纯新增枚举项，不影响既有模板（IOT-18）；字段来源 FDV6-W 协议 V1.3（02 §1/§2）。
    // 云帆不复用 project()（中物云专用），采集侧用 identifiers() 自有投影（02 §2）。
    FALL_DETECTOR_FDV6W("人体跌倒探测器", "fall-detector-fdv6w-v1", List.of(
            // 核心监测（accessMode=r）
            enumDef("online", "在线离线", Map.of(0, "离线", 1, "在线")),
            enumDef("heartBeat", "心跳包", Map.of(0, "异常", 1, "正常")),
            enumDef("someoneExists", "人体存在", Map.of(0, "无人", 1, "有人")),
            enumDef("motionStatus", "运动信息", Map.of(0, "无", 1, "静止", 2, "活跃")),
            numeric("movementSigns", "运动体征参数", "", "", "100"),
            enumDef("fallStatus", "跌倒状态", Map.of(0, "未跌倒", 1, "跌倒")),
            struct("fallPosition", "跌倒位置", List.of("x", "y")),
            enumDef("residentStatus", "静止驻留", Map.of(0, "无", 1, "有")),
            enumDef("askForHelp", "语音求助", Map.of(0, "正常", 1, "告警")),
            // 配置（accessMode=rw，供下行 set 校验）
            numericRW("installHeight", "安装高度", "cm", 0, 300),
            enumRW("humanSwitch", "人体功能开关", Map.of(0, "关", 1, "开")),
            enumRW("fallSwitch", "跌倒开关", Map.of(0, "关", 1, "开")),
            numericRW("fallHeightThreshold", "跌倒高度阈值", "cm", 30, 100),
            numericRW("fallDuration", "跌倒时长", "s", 0, 65535),
            numericRW("residentWarningDuration", "驻留时长", "s", 0, 65535),
            enumRW("residentWarningDurationSwitch", "驻留开关", Map.of(0, "关", 1, "开")),
            enumRW("sound_switch", "语音开关", Map.of(0, "关", 1, "开")),
            // 信息（accessMode=r）
            enumDef("initFinish", "初始化完成", Map.of(0, "未完成", 1, "完成")),
            text("hardwareModel", "硬件型号", 64),
            text("firmwareVersionWiFi", "WIFI固件版本", 64),
            text("firmwareVersion", "雷达固件版本", 64),
            text("firmwareVersionProduct", "设备软件版本", 64)),
    // 上报字段集：仅核心监测 9 字段实际经 property 帧推送并落 TD（2026-11-23 真机基线定版，
    // 见 reportIdentifiers() 注释）；配置/信息字段走 get 命令应答，不入时序库。
    Set.of("online", "heartBeat", "someoneExists", "motionStatus", "movementSigns",
            "fallStatus", "fallPosition", "residentStatus", "askForHelp"));

    private final String categoryName;
    private final String version;
    private final List<Map<String, Object>> definitions;
    private final Set<String> identifiers;
    private final Set<String> reportIdentifiers;
    IotThirdPartyModelTemplateEnum(String categoryName, String version, List<Map<String, Object>> definitions) {
        this(categoryName, version, definitions, null);
    }
    IotThirdPartyModelTemplateEnum(String categoryName, String version, List<Map<String, Object>> definitions, Set<String> reportIdentifiers) {
        this.categoryName=categoryName; this.version=version; this.definitions=definitions;
        var ids=new LinkedHashSet<String>();definitions.forEach(x->ids.add((String)x.get("identifier")));
        if (ids.size()!=definitions.size()) throw new IllegalArgumentException("模板字段重复");
        identifiers=Set.copyOf(ids);
        // 上报字段集（null=全部字段都是上报字段）：物模型/TD 列与采集投影共用（详见 reportIdentifiers() 注释）
        this.reportIdentifiers = reportIdentifiers == null ? identifiers : Set.copyOf(reportIdentifiers);
        if (!identifiers.containsAll(this.reportIdentifiers)) throw new IllegalArgumentException("上报字段集必须是模板字段子集");
    }
    public String categoryName() {return categoryName;}
    public String version() {return version;}
    public List<Map<String,Object>> definitions() {return definitions;}
    public Set<String> identifiers() {return identifiers;}
    /**
     * 上报字段集：设备在属性帧里会实际推送、需要落物模型/TD 的字段（须为 {@link #identifiers()} 子集）。
     *
     * <p>【云帆 2026-11-23 定版】TD 写入链路（IotDevicePropertyServiceImpl.saveDeviceProperty）以数据库物模型
     * 为准逐 key 过滤，不在物模型的属性直接丢弃。故物模型/超级表列 = 上报字段集 = 采集投影集，三者必须同源：
     * 云帆同步物模型只建监测 9 字段（online/heartBeat/someoneExists/motionStatus/movementSigns/fallStatus/
     * fallPosition/residentStatus/askForHelp），配置/信息 13 字段仅经 get 命令应答展示（命令日志+维护页快照），不入时序库。
     * 不传（null）的模板（中物云等）上报字段集=全部字段，行为不变（纯新增，IOT-18）。
     */
    public Set<String> reportIdentifiers() {return reportIdentifiers;}
    /** 上报字段集对应的物模型定义（物模型同步/TD 建列来源；与 reportIdentifiers() 同源过滤）. */
    public List<Map<String,Object>> reportDefinitions() {
        return definitions.stream().filter(d -> reportIdentifiers.contains((String) d.get("identifier"))).toList();
    }
    public static Optional<IotThirdPartyModelTemplateEnum> forCategory(String name) {
        return Arrays.stream(values()).filter(x->name!=null && x.categoryName.equals(name.trim())).findFirst();
    }
    /** 按模板标识（枚举 name）匹配；供「同步物模型」手动选择使用，与按分类名匹配的 forCategory 互不影响。 */
    public static Optional<IotThirdPartyModelTemplateEnum> forKey(String key) {
        return Arrays.stream(values()).filter(x->key!=null && x.name().equals(key.trim())).findFirst();
    }
    /** 只向IoT上报当前产品模板支持的字段；尚未验证的其他字段仍可在原始日志中观察。 */
    public Optional<ZhongwuyunIotAdapter.Observation> project(ZhongwuyunIotAdapter.Observation input) {
        var values=new LinkedHashMap<String,Object>();
        input.properties().forEach((k,v)->{if(identifiers.contains(k)) values.put(k,v);});
        if(values.keySet().stream().allMatch(k->Set.of("reportId","sourceTimestamp").contains(k))) return Optional.empty();
        return Optional.of(new ZhongwuyunIotAdapter.Observation(input.deviceId(),input.reportId(),input.sourceTimestamp(),Map.copyOf(values)));
    }

    private static Map<String, Object> numeric(
            String id, String name, String unit, String unitName, String max) {
        return definition(
                id,
                name,
                "double",
                "dataSpecs",
                Map.of(
                        "dataType",
                        "double",
                        "min",
                        "0",
                        "max",
                        max,
                        "step",
                        "0.1",
                        "unit",
                        unit,
                        "unitName",
                        unitName));
    }

    private static Map<String, Object> text(String id, String name, int length) {
        return definition(
                id, name, "text", "dataSpecs", Map.of("dataType", "text", "length", length));
    }

    private static Map<String, Object> list(String id, String name, String type, Object values) {
        return definition(id, name, type, "dataSpecsList", values);
    }

    private static Map<String, Object> option(String name, int value, String type) {
        return Map.of("dataType", type, "name", name, "value", value);
    }

    private static Map<String, Object> definition(
            String id, String name, String type, String specName, Object specs) {
        Map<String, Object> property =
                new LinkedHashMap<>(
                        Map.of(
                                "identifier",
                                id,
                                "name",
                                name,
                                "accessMode",
                                "r",
                                "required",
                                false,
                                "dataType",
                                type));
        property.put(specName, specs);
        return Map.of("identifier", id, "name", name, "type", 1, "property", Map.copyOf(property));
    }

    // ===== [IOT-DEPLOY] 2026-11-14 云帆 FDV6-W 辅助（additive，不改既有 numeric/text/list/option/definition）=====

    private static Map<String, Object> enumDef(String id, String name, Map<Integer, String> values) {
        return enumSpec(id, name, values, "r");
    }

    private static Map<String, Object> enumRW(String id, String name, Map<Integer, String> values) {
        return enumSpec(id, name, values, "rw");
    }

    private static Map<String, Object> enumSpec(String id, String name, Map<Integer, String> values, String access) {
        List<Map<String, Object>> specs = new ArrayList<>();
        values.forEach((v, n) -> specs.add(Map.of("dataType", "enum", "name", n, "value", v)));
        return definitionAccess(id, name, "enum", "dataSpecsList", specs, access);
    }

    private static Map<String, Object> numericRW(String id, String name, String unit, int min, int max) {
        return definitionAccess(id, name, "double", "dataSpecs",
                Map.of("dataType", "double", "min", String.valueOf(min), "max", String.valueOf(max),
                        "step", "1", "unit", unit, "unitName", unit), "rw");
    }

    private static Map<String, Object> struct(String id, String name, List<String> fields) {
        // struct 为列表型：成员规范存 dataSpecsList（ThingModelProperty 约定，参照 IotThingModelController.http）
        List<Map<String, Object>> members = new ArrayList<>();
        for (String f : fields) {
            // 每个成员是 ThingModelStructDataSpecs：dataType=struct（多态标识）+ childDataType=double + 嵌套 dataSpecs
            Map<String, Object> member = new LinkedHashMap<>();
            member.put("dataType", "struct");
            member.put("identifier", f);
            member.put("name", f);
            member.put("accessMode", "r");
            member.put("required", false);
            member.put("childDataType", "double");
            member.put("dataSpecs", Map.of("dataType", "double", "min", "0", "max", "65535", "step", "1"));
            members.add(member);
        }
        return definitionAccess(id, name, "struct", "dataSpecsList", members, "r");
    }

    private static Map<String, Object> definitionAccess(
            String id, String name, String type, String specName, Object specs, String access) {
        Map<String, Object> property = new LinkedHashMap<>(Map.of(
                "identifier", id, "name", name, "accessMode", access, "required", false, "dataType", type));
        property.put(specName, specs);
        return Map.of("identifier", id, "name", name, "type", 1, "property", Map.copyOf(property));
    }
}
