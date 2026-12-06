# 小享守护：设备与快检接口开发、启用及联调

更新：2026-11-10。最新依据：用户授权开发后台设备接口，供家属端读取设备状态、类型、实时体征并发起快检；2026-11-08 增量：history/report 响应透出供应商 H5 报告链接 reportUrl，小程序检测记录页可复制；2026-11-09 增量：App 两步添加设备的 step-2 绑定放开为覆盖换绑（演示版 last-write-wins），旧报告仍不继承，后台 admin assign 不变；同日增量：小程序实时数值（首页最近记录四格与设备详情体征）下方新增心电监护风格走势图 s-guard-ecg；2026-11-10 增量：小程序首页登录成功后自动重拉全部数据并恢复实时订阅（watch isLogin，修复登录后停留错误/空态）；同日增量：三方实时事件并行发布 EMQX（EmqxRealtimePublisher，QoS 0、失败冷却不阻塞历史），小程序新增 MQTT 直连订阅（sheep/guard/mqtt-realtime.js）与 SHOPRO_GUARD_REALTIME_MQTT 开关，首页/详情页可在 MQTT 直连与内部 WebSocket 间切换（详见第八节）；同日增量：快检页新增圆环进度（约 5 分钟线性估算、通知前封顶 99%），收到报告通知后自动打开简报页，报告页未就绪自动跟进轮询（见第四节末条）；2026-11-11 增量：MQTT 直连微信运行时报 ws 抛错 stub，加 forceNativeWebSocket 强制 browserStreamBuilder 走 polyfill 适配器（见第八节）。

## 当前交付状态

- 已新增后端源代码：设备授权查询、守护对象与设备分配、快检开始/状态/停止/简报/重试/历史；notice驱动可靠查询并保存报告。
- 已新增uni-app调用层并接入首页、设备列表、详情、快检、检测记录和简报页面。沿原登录与请求组件；其他业务页面继续演示。首页四格与详情体征的实时数值下方已挂心电风格走势图组件 s-guard-ecg（真实数值序列走纸式滚动，不伪造波形）。实时链路新增 MQTT 直连演示通道：IoT 并行双发 EMQX，小程序经 APISIX /guard-mqtt/* 订阅 guard/realtime/v1/{deviceId}，环境变量一键切换/回退（第八节）。
- **尚未对现有MySQL执行建表脚本，未启用真实接口开关，未重启用户IDEA中的服务。当前预览仍是设计样例。** 不应把编译或模拟测试通过写成真实设备联调完成。
- 原有管理员IoT接口、供应商两个回调路径不变；未开放扫码认领、配网、家庭共享和告警处置接口。

## 一、架构与数据边界

```text
uni-app会员登录 → /app-api/guard/device/**
  → Guard：守护对象/账号授权、快检会话、个人报告
  → IotGuardDeviceApi：集成本地调用 / 独立Feign调用
  → IoT：设备状态、类型、最新属性、现有供应商命令与MQTT采集

供应商 notice → 既有Guard Inbox提交 → 按serialNo+reportId精确匹配
  → 持久化NOTICE_RECEIVED → 后台查询简报 → 校验并保存 → REPORT_READY
  → 精确确认IoT当前任务完成（不额外调用供应商stop）
```

Guard不查询IoT表/Mapper/实现类；只依赖iot-api。IoT不引用guard-server。同一契约分别支持集成启动、Guard独立、IoT+Guard组合宿主。独立实际拓扑仍需联调验收。

内部RPC使用外置的服务调用凭据，和供应商回调无关。它不进入小程序、不写数据库或文档、不改变“不要求callbackToken”的决定。内部路径 `/rpc-api/iot/guard-device/**` 不作为前端接口；入口严格检查凭据与租户，并在IoT内部建立/恢复租户上下文。Guard独立Feign设置无自动重试、连接5秒/读取20秒。

## 二、账号、守护对象、设备

- “爸爸/妈妈”是业务守护对象，不是系统权限角色。一个对象可绑定多台设备，多个会员可分别获得该对象授权。
- 设备必须明确分配到对象，再授权当前租户的会员。默认没有授权记录就看不到设备；管理员看得到设备不代表会员自动有权。
- 网关子设备必须分别分配，不因为网关授权而自动开放。
- 设备列表按对象ID过滤，重名对象不混合。类型沿IoT：0直连、1网关子设备、2网关、3三方。
- 状态沿IoT：0未激活、1在线、2离线；不是用“通电”或App刷新判断。三方原10/30/60秒通信提示与15分钟无推送离线规则保留。
- 演示版（2026-11-09）App 两步添加设备的 step-2：设备已绑定另一对象（通常是其他会员的分组）时不再返回 409，直接覆盖为新对象（last-write-wins）；原会员稍后再添加该设备即可拿回绑定。覆盖不迁移旧报告：owned() 的对象匹配仍 403，旧快检记录不继承到新对象；step-1 的 guard_user_device 认领行保留（同撤销规则）。此放开仅限 App 端，后台 admin assign 仍返回 409；正式换绑（历史报告与活动任务迁移）需后续单独设计。
- 快检报告同时检查当前设备授权、当前对象绑定与发起会员。共享设备不会共享其他会员的个人报告；撤销授权后不能继续查询。

后台接口前缀 `/admin-api/guard/device-assignment`，管理员身份且权限 `guard:device:assign`：

| 方法 | 路径 | 请求 |
|---|---|---|
| POST | /subject/create | `{"name":"爸爸"}`，返回subjectId |
| GET | /subject/list | 当前租户对象列表 |
| POST | /assign | `{"deviceId":91,"subjectId":"实际对象ID"}`，校验IoT设备存在 |
| POST | /grant | `{"subjectId":"实际对象ID","memberId":实际会员ID,"enabled":true}`；false撤销 |

本轮是后台API，**尚未新增Vben分配管理页面或自动创建菜单权限**。非超级管理员需在现有权限系统配置该权限。memberId应从当前租户有效会员中选择，不使用后台管理员ID。

## 三、App接口

统一前缀 `/app-api/guard/device`，会员Token、原框架tenant-id；返回CommonResult `{code:0,msg:"",data:...}`。会员ID取已验证登录身份，不能由App传；租户取登录身份，不能借请求头跨租户。ID在响应中使用字符串；时间为epoch毫秒；缺失值null，实际体动0保留0。

| 方法 | 路径 | 参数与说明 |
|---|---|---|
| GET | /page | pageNo默认1、pageSize默认20、最大100；返回list/total，仅授权设备 |
| GET | /get | deviceId；详情、对象、类型、连接状态、指标、监测状态与快检能力 |
| GET | /realtime/get | deviceId；只读IoT最新属性，不启动监测 |
| POST | /quick-check/start | JSON `{"deviceId":91}`；头 `X-Request-Id`，1–64位字母数字及`_.:-` |
| GET | /quick-check/status | sessionId；只读本轮会话 |
| POST | /quick-check/stop | JSON `{"sessionId":"实际会话ID","version":当前版本}` |
| GET | /quick-check/report/get | sessionId；只读已落库简报，未就绪reportData=null；附 reportUrl（RESULT 回调 COMPLETED 时非空，否则null） |
| POST | /quick-check/report/retry | sessionId、version；仅有notice且FETCH_FAILED时重置查询任务 |
| GET | /quick-check/page | deviceId、pageNo、pageSize；当前发起人的记录数组，按创建时间倒序，每行附 reportUrl（同 report/get） |

列表item示意：

```json
{"deviceId":"91","subjectId":"实际对象ID","subjectName":"爸爸","available":true,"device":{"deviceId":"91","name":"智能睡测仪","deviceType":3,"state":1,"productId":"30","gatewayId":null,"serialNo":"612219200275","quickCheckSupported":true,"metrics":{"heartRate":{"value":73,"observedAt":1793343408451,"unit":"bpm"},"bodyMontion":{"value":0,"observedAt":1793343408451,"unit":""}},"monitoring":{"status":"monitoring","communicationLevel":"normal"}}}
```

以上是契约示例，不代表当前真实设备状态。available=false表示授权记录仍存在但IoT设备不可用，不伪造在线。快检能力须为三方、产品发布、连接启用、适配器和命令配置可用。其他类型不承诺支持快检。

`metrics`只透出已接入的heartRate/breathRate/bodyMontion/progress/inBed/vendorState，每项都有自己的observedAt；bodyMontion单位尚未正式确认，按原始值展示，不擅自称“次数”。无progress就不造百分比。观察时间来自IoT最新属性更新时间，**不是本次HTTP响应时间，也不等于设备独立心跳时间**。

`monitoring.status`是采集任务状态，`communicationLevel`是本轮通信质量；均不能替代device.state。JSON未知字段不得直接用作诊断。

## 四、快检状态与异常处理

- start_status：STARTING → STARTED；超时/不可确认 → START_UNKNOWN。UNKNOWN保留同一报告和设备占位，不自动重试start。
- report_status：WAITING_NOTICE → NOTICE_RECEIVED → FETCHING → REPORT_READY；失败进入FETCH_RETRY，最多3次，首次失败10秒、后续30秒退避，最终FETCH_FAILED。
- lifecycle_status：ACTIVE、STOP_REQUESTED、STOPPED、FINISHED、RECONCILIATION_REQUIRED。状态查询只读；停止不是正常出报告必经步骤。
- 开始先提交MySQL会话，再下发IoT指令。reportId服务端生成，总长31；从命令、notice、简报查询到入库完全一致。
- 同会员同X-Request-Id重复请求返回原会话，不再下发；同设备活动会话唯一键挡并发。已有后台监测任务时拒绝开始，不抢占后台任务。
- notice先到、start响应后到时分别更新两个维度，不把已获取报告改回等待通知。
- 旧报告/错误设备回调只保留原Inbox，不推进新会话。现有Inbox大小写不敏感，工作器另做Java精确匹配。
- 工作器每5秒轮询已提交Inbox，不阻塞供应商ACK；任务存会话行，60秒租约和条件更新支持重启恢复/多实例。租约过期可能重复只读报告查询，最终落库只允许租约持有者提交。
- 有效报告：供应商code=200、flag=true、data非空对象；若返回serialNo/reportId或snake_case关联ID，必须匹配。不把403、空结果、MQTT体征变化当成功报告。
- 成功后保存原响应和展示数据，再通过IoT API按精确报告号确认任务完成；不改变设备在线事实，不额外发送stop。确认失败按30秒后恢复重试，报告本身仍可读，设备占位保持直到确认。若IoT已切换其他报告，只结清旧会话占位，不修改新任务。
- 手动stop与retry使用version条件更新防重复。物理命令结果不确定保留待核查，不能通过页面重试批量创建新报告。
- /result继续保留原文接收；本轮只由HTTP /notice触发查询。MQTT COMPLETE_NOTICE/体征更新不是替代门槛。
- reportUrl透出（2026-11-08）：history/report响应附H5报告链接，联查guard_callback_inbox RESULT行payload_json顶层reportUrl（同reportId多行回调取最新行；仅status=COMPLETED且reportUrl非空才输出，FAILED/未收到回调=null；payload解析失败降级无链接，不报错）。URL安全校验沿用回调侧既有规范化（仅http/https绝对地址），不在透出链路重复校验。App端检测记录卡片“复制报告链接”按钮复制后浏览器打开；无链接不显示按钮；web-view页内打开暂缓（域名白名单未配）。
- 快检页进度环与自动跳转（2026-11-10，纯前端零后端改动）：检测进行中（WAITING_NOTICE 且 lifecycle 未 STOPPED/FINISHED）状态卡显示圆环百分比，按会话 createdAt 约 5 分钟线性估算、每秒刷新，通知到达前封顶 99%（不接设备 progress 物模型属性）；既有 3 秒状态轮询发现 reportStatus 进入 NOTICE_RECEIVED/FETCHING/FETCH_RETRY/REPORT_READY 即自动 navigateTo 报告页（同一次会话只跳一次；从报告页返回快检页不重复跳）；报告页未就绪状态每 3 秒自动跟进拉取（不清旧数据防闪烁），REPORT_READY/FETCH_FAILED 停止。手动结束监测后环退场回状态大字；演示模式显示「演示进度」环示意节奏。

## 五、表与脚本

执行新增脚本 `guard/sql/mysql/20261104_guard_device_app.sql`，6张Guard自有表：

| 表 | 用途 |
|---|---|
| guard_device_subject | 守护对象名称 |
| guard_subject_device | 设备与对象的显式关系 |
| guard_subject_member | 会员对对象的授权/撤销 |
| guard_quick_check_session | 本轮报告号、身份、状态、幂等、活动占位；同时承担持久查询任务及租约 |
| guard_quick_check_report | 简版原响应、展示数据与查询时间 |
| guard_quick_check_action | 开始/通知/查询/停止等状态轨迹 |

复用 `guard_callback_inbox`、`guard_integration_exchange_log`、`iot_integration_exchange_log`；不存在时先导入各自既有建表脚本。MQTT仍走原IoT→Redis最新属性/TDengine历史，不把高频体征复制到Guard MySQL。

与旧设计差异：本轮按最新首版范围使用quick_check表；`guard_measurement_design.sql`仍是未实施草案，不能再同时创建另一套同功能业务。如果环境中其他模型已实施measurement表，应先核对再迁移，不运行两套链路。

MySQL5.7/InnoDB/utf8mb4_unicode_ci；关联标识用二进制比较规则；无SKIP LOCKED、窗口函数或8.x排序规则。DATETIME使用JDBC/JVM配置时区，Guard各实例与连接统一Asia/Shanghai，禁止混用不同默认时区。原IoT本地属性时间按Asia/Shanghai转epoch。

## 六、如何启用

1. 检查并备份目标库结构；执行上面的增量脚本，确认3张既有Inbox/交互表均存在。**助手尚未执行SQL。**
2. 外置配置（参考仓库guard/config/device-app.example.yaml）：

```yaml
guard:
  device:
    enabled: true
    iot-service-key: ${GUARD_IOT_SERVICE_KEY}
    # 独立Guard才配置实际IoT URL；集成模式不请求自己
    # iot-url: http://实际IoT服务地址
    report-poll-ms: 5000
  zhongwuyun:
    callback:
      enabled: true
yudao:
  iot:
    guard-service-key: ${GUARD_IOT_SERVICE_KEY}
```

两个服务配置同一外置随机值，至少32字符。独立时分别放到各自配置；这不是供应商callbackToken，也不是App请求头。原供应商HTTP、签名、MQTT、回调数据源配置继续使用已验证配置，不复制凭据到此文档。

3. 由用户在IDEA重启所选部署入口；只保留一套采集/恢复任务执行者。助手不启动/停止用户后端。
4. 管理员创建对象、assign设备、grant会员（小程序登录的memberId），再使用会员Token验证page/get。
5. uni-app本地环境增加 `SHOPRO_GUARD_DEVICE_API=true` 并重新编译。关闭时保留设计演示；开启后首页与设备链路只读真实接口，失败不回退样例。
6. APISIX将 `/app-api/guard/**` 路由到Guard宿主，后台分配接口同理；原两个 `/v2-pass/guard/report/*` 仍进入同一Guard业务数据源。不要将App路由改成免登录。
7. 先验证授权设备列表，再确认现场就位后手动开始快检，等待notice，再查看同一session报告。未实测前不声称出报告成功。

## 七、测试与边界

已实施测试：GuardDeviceFlowTest（幂等、并发、权限隔离、错误通知、回调早到、报告校验/落库、供应商失败、报告链接透出（15/15绿，2026-11-08））、IotThirdPartyMonitoringTest（原行为及精确报告命令/完成确认）、GuardReportCallbackTest（匿名供应商回调、验证、失败回执、并发去重）、EmqxRealtimePublisherTest（禁用空操作、QoS 0 无 retain 发布、失败重置不外抛、冷却跳过重连（4/4绿，2026-11-10））。H2事务测试使用与MySQL脚本同源的兼容DDL，不等同MySQL实机验收。

最终编译/打包、uni-app跨端编译及测试结果以本轮交付记录为准。真实MySQL迁移、真实设备开始/回调/出报告、实际独立部署与微信真机视觉仍待环境启用后验收。没有调用真实设备或改已有采集配置。


### 本轮实际验证记录（2026-11-04）

- 后端35项测试通过：GuardDeviceFlowTest 8、GuardReportCallbackTest 6、IotThirdPartyMonitoringTest 17、IotGuardDeviceApiTest 4（含真实MVC契约映射、内部凭据、租户上下文恢复、批量上限）。均不操作真实设备。
- yudao-server与iot-guard-server组合宿主打包通过；IoT/Guard普通JAR与exec JAR保留。打包不等于独立拓扑上线验收。
- uni-app官方编译器：H5、微信小程序编译通过；保留原项目3项鸿蒙兼容提示，未宣称全平台真机通过。
- 前端本地回归：授权请求选项、相同请求ID、未激活/缺失指标/体动0、空列表、请求失败不回退样例、按对象ID隔离均通过；原演示页面/分类切换/消息搜索与已读回归通过。
- 既有回调测试补齐交互日志表fixture，并在测试中隔离不需要的Redis自动配置；未为通过测试关闭实际应用的鉴权或持久化。

独立Guard若有spring.cloud.openfeign默认超时覆盖，请在实际部署配置中显式设置：

```yaml
spring:
  cloud:
    openfeign:
      client:
        config:
          iot-server:
            connectTimeout: 5000
            readTimeout: 20000
```

此项只影响内部RPC等待，物理指令仍不自动重试；超时保留待核查状态。

## 八、实时链路 MQTT 直连（演示版，2026-11-10）

三方设备实时事件新增并行 MQTT 通道，小程序可绕过内部 WebSocket 直连 EMQX 订阅；Redis→Guard→WebSocket 旧链路不变，两链路并行双发，由小程序侧环境变量切换，互不影响。

链路（测试环境）：

三方设备 → IoT 采集（IotThirdPartyCollector）→ IotRegisteredDeviceRealtime.publish
  ├→ Redis Pub/Sub iot:registered-device:realtime:v1 → Guard → WebSocket → 小程序（旧链路，不变）
  └→ EmqxRealtimePublisher → EMQX 192.168.11.243:1883，topic `guard/realtime/v1/{deviceId}`（QoS 0 不 retain，payload 与 Redis 频道事件 JSON 同构）

小程序 → `wss://example.invalid/guard-mqtt/mqtt`（443 WSS）→ APISIX `/guard-mqtt/*`（WS 升级+路径重写）→ EMQX 8083 `/mqtt`

- topic 家族 `guard/realtime/v1/*` 与 Android OTA `thing/ota/*` 完全隔离；按设备粒度订阅（沿用「IoT 不查 Guard 授权」拍板：演示期知道 deviceId 即可收，EMQX 匿名放行）。
- IoT 侧配置（仓库根 .iot-local.properties，不进 git；模板 yudao-module-iot/config/iot-local.properties.example 含测试/生产两段）：`yudao.iot.emqx.publisher.enabled / broker-uri / topic-prefix / retry-seconds`。发布失败仅告警并冷却（默认 10s），不阻塞 Redis 扇出与历史入库；[IOT-DEPLOY] 双模式兼容，集成/独立部署同配。
- 小程序侧（uniapp .env）：`SHOPRO_GUARD_REALTIME_MQTT=true` 走 MQTT（新增 sheep/guard/mqtt-realtime.js，订阅契约与 home-realtime/realtime 同构，applyRealtime 零改动；mqtt.js 5.16.1 裸包名 import，子路径 'mqtt/dist/mqtt.esm.js' 经 exports "./dist/*"→"./dist/*.js" 映射拼成 .js.js 解析失败）；改回 false 即回退内部 WebSocket。`SHOPRO_GUARD_MQTT_URL` 可覆盖连接地址，缺省内置测试域名。微信运行时无 self/window/navigator/AbortController/WebSocket 构造器，由 mqtt-mp-polyfill.js 补齐（mqtt.js 内嵌 abort-controller shim 顶层解构 self/window，两者皆无时抛 AbortController TypeError 崩整个 app，页面/组件注册全部失败；另 bundle 内个别模块裸访问 navigator.language 无守卫，无 navigator 时抛 language TypeError 页面级崩溃，页面已注册但加载即崩；polyfill 的 navigator 全局注入在微信 devtools 环境实测不生效——新 bundle 崩溃行号较上轮 +7 恰为 stub 位移（代码已编入）仍崩，最终靠守卫补丁根治，见 vendored 副本处）；mqtt 改用项目内 vendored 副本 sheep/guard/mqtt.esm.js（node_modules/mqtt/dist/mqtt.esm.js 拷贝＋1 处守卫补丁）相对路径 import——裸包名会被归并进 common/vendor.js 且 vendor require 被编译器强制排在 app.js 首位、bundle 在 app 启动顶层初始化，polyfill 放 main.js 或页面模块都抢不到时序（实测 main.js 第一句 import 仍被重排到 vendor 之后）；本地副本不走 vendor 归并，与 mqtt-realtime.js 同一条 require 链、polyfill 必先执行；副本内全文件唯一无守卫的 navigator.language 处已直接打 typeof 守卫补丁（与文件内其余 6 处守卫同形态，navigator 缺失时 LANG 取 undefined），源+产物双改——产物直接改后微信开发者工具点「编译」即生效，无需回 HBuilderX 重编；升级 mqtt 版本时重新拷贝、同步 mqtt-realtime.js 头注释并重打守卫补丁，main.js 顶部 polyfill import 保留作尽早兜底（幂等）。2026-11-11 增补：微信 devtools 首页 MQTT 连接报 `ws does not work in the browser`——5.x 浏览器 bundle 以 window.document/WorkerGlobalScope/ReactNative 三检测判环境，小程序全不中被判非浏览器，wss 注册 Node 风格 streamBuilder 去 new 内置 ws 抛错 stub（polyfill 注入的全局 WebSocket 该路径走不到）；按用户拍板方案 A 在 mqtt-realtime.js connect options 加 `forceNativeWebSocket: true`（5.x 官方开关）强制切 browserStreamBuilder，用全局 new WebSocket（即 polyfill 适配器，onopen/onmessage 回调风格匹配），URL 保持 wss://（非 EMQX 4.x 文档的 wxs 协议，不换版本零 vendor 改动）；适配器补 OPEN/CONNECTING/CLOSING/CLOSED 常量与 bufferedAmount；同日实测 TA 裸 `new WebSocket` 再抛 `WebSocket is not a constructor`——微信沙箱 globalThis 属性注入对裸标识符不可见（同 navigator 现象，self 可用是原生提供非注入成功），增官方 `createWebsocket` 连接选项注入点：闭包经 `globalThis.UniWebSocketForMqtt` 属性读取取适配器（属性读写可靠，裸标识符不可靠），H5 回退原生构造器；polyfill 同步挂该自定义全局并把 WebSocket 注入条件收紧为「非构造器才覆盖」；源+产物双改四文件，微信开发者工具点「编译」即生效。微信真机需把 wss 域名加入小程序后台 socket 合法域名（开发工具可勾「不校验」）。
- APISIX 路由（用户已建并实测握手 101，见登记簿需求 10：upstream http:192.168.11.243:8083 + enable_websocket + proxy-rewrite 归一 /mqtt；下方为该路由的核对参考）：

```yaml
# EMQX 8083 MQTT-over-WebSocket upstream
upstreams:
  - id: emqx-ws
    type: roundrobin
    nodes:
      "192.168.11.243:8083": 1
routes:
  - uri: /guard-mqtt/*
    upstream_id: emqx-ws
    plugins:
      enable_websocket: {}
      proxy-rewrite:
        regex_uri: ["^/guard-mqtt/(.*)", "/$1"]
```

  /guard-mqtt/mqtt 经 proxy-rewrite 归一为 /mqtt，命中 EMQX 8083 默认 WS 端点；APISIX 的 MQTT 设备直连流量与该 WS 通道互不干扰。链接不通时优先核对该路由形态。
- 生产前必做：IoT 侧换生产 EMQX 地址（模板生产段 ${EMQX_BROKER_URI} 占位）；EMQX 开启认证+ACL（测试环境匿名，Dashboard 密码等凭据按 CREDENTIALS.txt 模式存服务器本地，不入库）；小程序换正式 wss 域名并进微信合法域名清单。
- 验收路径：用户 IDEA 重启 IoT 所在服务后，三方设备推数据 → EMQX Dashboard（18083）Monitor 页看 guard/realtime/v1/{deviceId} 消息 → 小程序首页/详情页心电波形滚动。APISIX 路由未就绪时 .env 改 SHOPRO_GUARD_REALTIME_MQTT=false 回退旧链路。

## 2026-11-18 增量：小程序添加中物云设备后自动订阅

- 入口不变：`POST /app-api/guard/device/bind`。Guard 持久化会员设备认领后，经 `IotGuardDeviceApi.ensureSubscription` 调用 IoT；聚合部署为本地 API，独立部署沿用 Feign，不跨模块访问表或实现。
- 内部契约：`POST /rpc-api/iot/guard-device/ensure-subscription`，JSON body 为平台设备 ID 数字，沿用内部服务密钥和 `tenant-id` 校验。不是给小程序直接调用的端点。
- IoT 以设备所属产品的三方连接为准，只对 `deviceType=3`、`adapterType=zhongwuyun` 补充 `iot_third_party_connection.device_ids`。设备尚未接收第一条消息时，用 `external_device_id` 或回退 `device_name` 作为供应商编号，并补齐设备来源字段。未激活不会阻止此流程。
- 连接行在事务内加 `FOR UPDATE` 锁，和后台连接编辑共用锁路径；保留其他设备编号与凭据，不覆盖其他连接，不改变物模型、产品、激活状态。重复调用不重复添加。名单仍限制 100 台，超限或来源冲突明确返回错误。
- 提交后刷新设备内存快照并发出既有 Redis 失效通知。采集器继续作为唯一 MQTT 连接所有者，通常在下一轮约 3 秒的协调周期发现配置变化、重新订阅；连接失败按原有重试机制处理。
- App 添加响应新增可选 `subscriptionState`：`PENDING` 表示名单已保存、等待采集器确认；`WAITING_ENABLED` 表示产品未发布或连接停用；`SKIPPED` 表示其他厂商沿用原流程。配置保存成功不等于 broker SUBACK 成功，以 `[三方MQTT订阅成功]` 日志及实际消息为准。
- 订阅不自动开始/结束检测、不自动生成报告。产品发布和连接启用前提保持原逻辑；服务重启后从数据库恢复名单。原有直连、网关、子设备和及时优流程不变。
- 如果认领成功后 IoT 调用失败，接口返回错误而非伪成功；认领记录保留。用户再次添加同一设备会幂等修复配置，不重复认领、不发送检测命令。没有新增表或迁移 SQL。
- 验证：新增 Guard 添加/失败重试/非三方隔离测试，IoT 名单幂等/首条消息前补齐来源/租户/容量/冲突/其他厂商隔离测试及 HTTP 契约鉴权测试；采集器订阅 ACK 与重连测试继续复用。真实聚合 App 添加与独立 Feign 拓扑仍需在用户重启部署后验收。

## 2026-11-18 增量：点击开始快检自动结束旧任务并重开

- 对外接口仍为 `POST /app-api/guard/device/quick-check/start`，不需要前端先调用停止接口。通过授权与能力校验后，若 IoT 返回 `monitoring/starting/stopping/unknown`，后端使用该快照中的原 `serialNo + reportId` 调用现有 IoT `stop` 契约。只有明确返回 `stopped/completed` 才继续创建新会话和调用三方 `start`，新一轮使用新报告号。
- 已知 Guard 活动会话保持原会员、守护对象归属及版本校验；原任务属于另一会员或报告身份不一致时不自动覆盖。没有 Guard 会话的后台/遗留 IoT 任务，按当前已授权设备及 IoT 原报告号精确停止。中控端 `hubStart` 的既有行为不变。
- Guard 遗留 `STARTING` 行本身不再阻止此自动分支；IoT 命令锁决定供应商调用是否仍在执行。正在执行的停止、锁冲突、缺失报告号、停止失败或执行结果不明确，均不继续发起新检测，不伪造停止成功。
- `X-Request-Id` 幂等规则不变，同一成功请求重发返回同一新会话，不会再次结束/开始。成功停止的旧 Guard 会话释放设备活动槽；原报告及回调记录保留。
- IoT 原有三方请求日志记录实际 stop/start；不绕过 IoT 直调供应商。前端 start 请求超时统一为 60 秒，容纳先结束再开始两个供应商调用。无需改表。
- 验证覆盖：四种 IoT 忙状态、无 Guard 会话、遗留本人成为 STARTING 的会话、停止未确认、报告号缺失、重复请求和其他会员隔离；IoT 层验证旧报告 stop → 新报告 start 的调用顺序。真实设备闭环在用户重启后实测。
