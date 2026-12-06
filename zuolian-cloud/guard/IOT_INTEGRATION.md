# 中物云设备实时监测与芋道 IoT 接入方案

更新日期：2026-10-29。

## 本轮实际监测结果

按用户确认现场已就位，沿用设备612219200275，执行GuardMonitoringLiveTest：先精确订阅v1/monitor/devices/612219200275/stream，再调用/openapi/v2/monitoring/start一次。

- HTTP200、业务code=200、flag=true、status=1，返回“监测任务启动成功”。
- 本轮reportId：G80619fad588140ea9ee49797。
- 收到与该设备、该reportId匹配的VITAL_DATA：heartRate=70，breathRate=18。
- 测试1项通过，invalidPackets=0。progress未提供可用值，不补造百分比。
- 本轮接收测试达到条件后关闭测试订阅；未发送stop，也未重复start。此次不是常驻采集进程，不代表已收到检测完成通知、最终报告或已写入IoT。

## 当前 IoT 真实配置

只读查询现有MySQL确认：

| 内容 | 当前值 |
| --- | --- |
| 设备device_name | 612219200275 |
| 内部设备ID | 86 |
| 产品ID | 25 |
| 产品名称 | 智能床垫 |
| 租户ID | 1 |
| 产品protocol_type | mqtt |
| 产品serialize_type | json |
| 该产品未删除物模型数量 | 0 |

本轮没有创建或改动产品、设备、物模型，也未将测试数据写入TDengine业务表。

## 结论

可以接入。第三方设备继续连接中物云，由适配程序接收中物云推送并转换成芋道消息，不要求更换硬件固件。两边都使用MQTT，不代表Topic、认证、设备身份和消息体天然相同；不能将供应商原JSON直接当成芋道标准消息。

按官方基础管理顺序，先补齐产品、物模型、设备三部分。本台设备和产品已有，不应再重复创建，先补物模型，再同步/发布生成TDengine属性表。

## 建议的首期接入路径

```text
第三方设备 → 中物云平台 MQTT
                  ↓ 精确订阅
          中物云适配器（guard侧业务/独立采集进程）
                  ↓ 字段转换、去重、设备映射
          芋道 MQTT 网关（使用芋道设备认证）
                  ↓ 现有 Redis 消息总线
          IoT 业务模块（当前聚合于yudao-server）
                  ↓
          Redis 最新属性 + TDengine 历史与消息
```

本方案复用现有mqtt产品和标准协议，不让guard跨模块调用IoT Mapper/Service，不直接双写Redis和TDengine。IoT协议网关仍是独立入口，yudao-server聚合IoT业务模块不等于已经启动MQTT接入网关；网关与业务服务必须使用相同环境的消息总线。

如果之后需要原生云接入协议而不走MQTT桥接，可以按官方自定义协议指南在iot-gateway扩展协议，复用消息标准化及IotDeviceMessageProducer；这是另一条实现路线，当前未实施，不要同时开启两套采集执行者导致重复写入。

## 需要定义的物模型与映射

| 中物云来源 | 建议IoT标识 | 类型/说明 |
| --- | --- | --- |
| VITAL_DATA.payload.heartRate | heartRate | 数值，bpm；异常/无效值按供应商规范处理，不用0代替缺失 |
| VITAL_DATA.payload.breathRate | breathRate | 数值，次/分 |
| DEVICE_STATE.payload.state | vendorState | 保留供应商枚举：1升级、3离床、4在床、5故障、6离线、9待供应商确认异常含义 |
| DEVICE_STATE.state=4/3 | inBed | 4为true、3为false；其他状态不强行解释为离床 |
| VITAL_DATA.payload.progress | progress | 仅实际报文存在且合法时上报；本轮未取得可用值 |

reportId是检测会话标识，需在guard的检测任务/设备映射中保留，不把它当成IoT设备ID。IoT设备ID=86与供应商deviceId=612219200275不是同一命名空间。tenantId从可信配置或设备归属解析，不从供应商JSON直接采信。

建议的芋道业务报文结构（需在网关认证、Topic及物模型配置完成后发送）：

```json
{
  "id": "vendor-message-unique-id",
  "method": "thing.property.post",
  "params": {
    "heartRate": 70,
    "breathRate": 18
  }
}
```

注意当前项目枚举的实际方法名是thing.property.post，不是thing.event.property.post。Topic按当前MQTT网关文档与产品Key、deviceName生成，认证使用芋道设备的凭证，不复用中物云MQTT账号或AK/SK。

## 已核对的源码路径

- iot-gateway.service.device.message.IotDeviceMessageService.sendDeviceMessage：根据productKey/deviceName获取已登记设备，补充内部deviceId/tenantId/serverId及消息ID，再送入公共消息总线。
- iot-core.mq.producer.IotDeviceMessageProducer：将标准IotDeviceMessage投递到iot_device_message。
- iot-server.mq.consumer.device.IotDeviceMessageSubscriber：进入可信租户上下文，调用业务处理。
- IotDeviceMessageServiceImpl：thing.property.post进入saveDeviceProperty；设备消息进入既有日志流程。
- IotDevicePropertyServiceImpl：按物模型验证并转换属性，合法数据写历史和最新属性。产品物模型为空时不会自动保存任意供应商字段。

当前实现的属性历史主时间使用服务端System.currentTimeMillis，不能只设置消息reportTime就声称已按供应商采集时间保存。适配时必须保留供应商原始timestamp；如果要以采集时间绘制历史曲线，需明确扩展契约和存储语义，并测试乱序、补传和去重。

## 接入验收顺序

1. 给产品25增加最小heartRate、breathRate、vendorState/inBed物模型，并执行发布或同步物模型。
2. 核对IoT协议网关实际运行、MQTT端口、设备认证和Redis消息总线；不要把中物云broker误当成芋道broker。
3. 建立供应商设备/序列号与IoT设备86、租户1、产品25的可信映射。
4. 适配器先订阅，再启动检测；校验Topic与deviceId一致，实时数据校验本次reportId和时间，区分保留消息、重复消息、历史补传。
5. 转换成标准属性上报，先用一台设备完成设备页面最新值与TDengine历史查询验证。
6. 覆盖断线重连、重复消息、无效数据、乱序、设备离床/故障、数据过期及采集进程重启。订阅成功只代表连接broker，不代表患者设备在线。
7. 再接场景联动/告警。开始/结束检测的下行服务需要单独映射到中物云HTTP API，不能默认芋道任意设备命令会被供应商支持。

此前方案状态已更新：七个物模型已自动配置，真实数据经内部 Redis 总线进入 IoT 并完成最新值/历史查询验证。持续运行的托管采集器尚未实施。详见文末联调记录。

## 参考文档

<!-- - https://cloud.iocoder.cn/iot/build/#_4-1-第一阶段-基础管理-必读 -->
<!-- - https://cloud.iocoder.cn/iot/protocol-mqtt/ -->
<!-- - https://cloud.iocoder.cn/iot/protocol-custom/ -->
- 本地《三方API.md》2.1、3.1和本次真实监测日志。


---

# 中物云自动适配与物模型联调验证

更新日期：2026-10-29

## 本次范围与结果

先验证一台已登记设备的完整数据链路。自定义设备类型、新建连接配置表、后台配置页面、未知设备自动注册均暂缓。

设备 `612219200275` 已完成：订阅供应商 MQTT → 启动新一轮检测 → 接收三条真实体征 → 自动转换标准属性 → 现有 IoT 消息处理 → Redis 最新值及 TDengine 历史验证。

| 项目 | 实测结果 |
| --- | --- |
| 产品 | ID 25，智能床垫，ProductKey `UxZdH2jzfuYzZmt2` |
| 内部设备 | ID 86，租户 1；供应商设备号不是内部主键 |
| 本轮 reportId | `G67c75b5f21414b5aab2523d9` |
| 三条心率 | 80、80、79 次/分 |
| 三条呼吸 | 18、18、18 次/分 |
| Redis 最新属性 | reportId、sourceTimestamp、心率、呼吸与最后一条实际消息一致 |
| TDengine 历史 | heartRate、breathRate、reportId 各查询到本轮三条记录 |
| 实际联调测试 | 1 项通过，0 失败；此前转换单元测试 4 项通过 |

## 已自动配置的物模型

模板版本 `zhongwuyun-v1`，七个只读属性：

| 标识 | 类型 | 说明 |
| --- | --- | --- |
| heartRate | double | 心率，保留小数 |
| breathRate | double | 呼吸频率，保留小数 |
| progress | double | 仅报文实际存在合法值时上报 |
| vendorState | enum | 1升级、3离床、4在床、5故障、6离线、9未知异常 |
| inBed | bool | 仅状态4转true、3转false；故障、离线不当成离床 |
| reportId | text | 本轮检测标识，最长31字符 |
| sourceTimestamp | text | 保留供应商采集时间，最长20字符 |

已通过现有管理 API 新建这七项、发布产品、同步 TDengine 表结构。再次执行创建数为0，不重复创建或覆盖已有模型；已有字段不兼容会停止，已发布产品缺字段也不会自动撤销发布。数值范围是存储技术边界，不是医学告警阈值。

框架使用共用 Numeric/BoolOrEnum 类，嵌套 dataSpecs.dataType 经 Jackson 返回可能为 int/bool；实际属性类型看 property.dataType。兼容校验严格检查外层类型、范围、单位、枚举等有效约束，忽略该嵌套序列化类型标签。

## 实现与处理路径

- `guard/guard-server/src/main/java/cn/iocoder/yudao/module/guard/framework/zhongwuyun/iot/ZhongwuyunIotAdapter.java`：可复用的协议转换器，不依赖 IoT server，不访问其 Mapper/DAO。
- `guard/guard-server/src/test/java/cn/iocoder/yudao/module/guard/ZhongwuyunIotAdapterTest.java`：小数、缺失字段、设备身份、状态语义及模板单元测试。
- `guard/guard-server/src/test/java/cn/iocoder/yudao/module/guard/GuardIotBridgeLiveTest.java`：显式开启的真实联调测试，自动配置模型、订阅、启动、转换、发送三条并验证存储。

```text
中物云 MQTT 指定设备 topic
  → ZhongwuyunIotAdapter 校验并转换
  → IotDeviceMessage（thing.property.post）
  → 现有 IoT Redis 内部消息总线
  → 已运行的 yudao-server IoT 消费者
  → 正常物模型校验、Redis 最新属性、TDengine 历史
```

本轮没有通过原生 IoT MQTT 协议网关，也没有直接写入 Redis 属性缓存或 TDengine 表。测试持有已核验设备的内部 ID、租户及本机管理授权，通过可信内部总线进入原有处理链路。Redis 总线不能开放给外部供应商。

转换器检查精确 topic 和消息 deviceId、大小、有效载荷、采集时间与数值；测试仅接收本轮 reportId 的非保留消息，去除本轮重复样本。tenantId 使用可信配置，不采信供应商载荷。只订阅 `v1/monitor/devices/612219200275/stream`。

联调前已检查现有启用场景/转发规则，未发现匹配产品25/设备86的消息规则。本轮没有配置新的告警、短信或外部转发。

## 如何重复验证

要求：本机 yudao-server 48080 已运行；对应 MySQL、Redis、TDengine 可用；产品与设备已登记；人员按设备要求就位；私有供应商配置文件存在。真实测试会启动一次检测，不自动重试开始命令。

在项目根目录使用 JDK21 和 Maven，指定 `GuardIotBridgeLiveTest`，开启 `guard.iot-bridge-live-test=true`；提供 `guard.iot.product-key`、本机测试管理身份 `guard.iot.access-token` 和私有配置路径 `guard.local-config`。测试禁止远程管理地址，仅允许 localhost/127.0.0.1。默认门控关闭，常规单元测试不会调用供应商。

- 仅配置模型：额外指定 `guard.iot.setup-only=true`，不启动检测。
- 完整流程：额外指定 `guard.iot.start-monitoring=true`，先订阅，再启动一次新检测，最多等待45秒收集三条。
- 不重新开始检测：不设置 start-monitoring，显式提供已有的 `guard.iot.report-id`。

私有配置、供应商凭据与管理令牌不要写入本文或提交到仓库。使用本地测试身份不代表生产环境可以免鉴权写入总线。

## 当前边界与后续工作

本次证实真实体征可以自动转换并进入现有 IoT 最新值与历史；尚未实现服务启动后永久采集的托管订阅器。当前由显式测试承载采集编排，三条验证完成后断开 MQTT；没有发送结束检测指令。

DEVICE_STATE 的转换有单元测试，但本轮三条真实体征验收不代表已完成在床/离床转换后的真实入库验收，也不代表报告查询或回调链路同时验证完成。

IoT 当前历史主时间使用服务端接收时间，另存 sourceTimestamp 保留采集时间；尚未支持按来源时间纠正乱序或补传。内存去重和确定性消息 ID 不等于跨进程持久化幂等。

正式常驻接入前，需要完善断线重连、多实例唯一采集、持久化幂等、乱序与过期策略、失败重试、配置与凭据管理及监控。再推进后续自定义设备类型和后台管理设计。
