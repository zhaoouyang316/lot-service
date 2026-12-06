# Android 端 MQTT 接入说明（OTA 增量更新通道）

> 交接对象：Android 守护中控 App 开发
> 需求背景：设备 OTA 增量更新（APK 升级推送），设计稿见需求文档 `08_设备OTA增量更新设计.md`
> 状态：连接通道已实测可用（2026-11-10）；OTA 全链路后端已落地（2026-11-11：MQTT 桥/版本比对/免登录下载，单测 34/34 绿，待真机联调）。**最终契约以 `yudao-module-iot/ANDROID_OTA.md` 为真源，本文已同步为落地版契约**

---

## 一、连接参数

| 参数 | 值 | 说明 |
|:--|:--|:--|
| 协议 | MQTT 3.1.1（**Android 公网首选 over TCP**；over WebSocket 亦支持） | 公网 TCP 经 NPS 穿透直达 EMQX（不经 APISIX）；WSS 经 APISIX（2026-11-18 P2 修复后长连接稳）；两者连同一 broker，topic 互通 |
| 连接 URL（公网首选） | `tcp://example.invalid:8270` | NPS 穿透→243 EMQX 1883；OTA 升级 + 实时订阅共用此连接（2026-11-18 用户定案） |
| 连接 URL（WSS 备选） | `wss://example.invalid/guard-mqtt/mqtt` | APISIX→EMQX 8083；握手带 `Sec-WebSocket-Protocol: mqtt` 子协议；小程序体征推送也走此入口 |
| 内网调试兜底 | `tcp://192.168.11.243:1883` | 仅本地联调，不进正式公网口径 |
| 端口 | TCP 8270 / WSS 443（URL 隐含） | 生产 TCP 入口域名/端口按生产规划（见详细需求设计 §19 N1） |
| clientId | `guardHub-{deviceName}` | 唯一且稳定；规则 = productKey + deviceName（deviceName 最终规则待后端拍板，先按建档下发的值） |
| userName / password | **暂无（测试环境匿名放行）** | 正式上线前会开启一机一密认证，届时由建档流程下发账号，连接时传入即可，其余不变 |
| cleanSession | `false` | 离线期间 broker 保留 QoS1 订阅消息，上线补收 |
| keepAlive | 建议 60 秒 | 移动网络下别低于 30 秒 |
| QoS | 订阅/发布均用 QoS 1 | 至少一次送达，端上按 clientId+messageId 去重 |
| 自动重连 | 开启（库自带或自实现） | 指数退避，重连成功后**重新 subscribe**（部分 broker 场景订阅不随会话恢复，稳妥起见重订） |

**注意**：Java 后端走内网 TCP 1883 直连 EMQX，与 Android 公网入口是同一 EMQX 的不同入口，topic 层互通——Android 发布的进度后端能收到，这是链路基础。Android「主控设备维护」的 H1–H7 管理接口走 **HTTP** `https://example.invalid/app-api/guard/hub/**`（X-Hub-Id 鉴权，P1 已修无需带 tenant-id 头），**不走 MQTT**。

## 二、Topic 规范

| 方向 | Topic | 用途 |
|:--|:--|:--|
| Android **订阅** | `android/ota/{deviceKey}/upgrade` | 收升级任务指令（QoS1） |
| Android **发布** | `android/ota/{deviceKey}/progress` | 上报版本/进度/结果（QoS1） |
| （后端订阅，供了解） | `android/ota/+/progress` | 后端通配收集所有设备进度 |

- `{deviceKey}` = 建档下发的设备名（iot_device.deviceName，产品内唯一），**同一台设备两个 topic 的该段完全一致**，别拼错。
- `android/ota/` 为 Android OTA 专用命名空间（服务端桥直连 EMQX 发布，topic 前缀可配，默认即上述）；小程序等其他客户端走 `/guard/` 用户命名空间，与 App 无交集。
- 服务端桥 cleanSession=true 不保留会话：设备**离线期间的 upgrade 指令不补投**，重新上线发 `version_report` 即重新触发（另有每 24h 服务端定时比对兑底）。

## 三、业务交互流程（2026-11-11 后端已落地，最终契约见 `yudao-module-iot/ANDROID_OTA.md`）

```
Android 连接 ──▶ 发 step=version_report（启动必查，服务端比对版本并记设备上线）
                        │ 版本落后且有新版固件
                        ▼
后端发布 upgrade 指令 ──▶ Android 按 strategy 处理（0=提醒用户确认 / 1=静默强制）
                        │
                        ▼
              HTTP 下载 fileUrl（Range 断点续传 + 摘要校验）
                        │
                        ▼
              全程向 progress topic 发布进度（平铺 JSON）
              downloading → verifying → installing → done / failed
```

**下行 upgrade 指令 payload（平铺 JSON，无 thing 包装）**：

```json
{
  "version": "2.1.0",
  "fileUrl": "https://example.invalid/v2-pass/iot/ota/download?token=xxx",
  "fileSize": 20971520,
  "fileDigestAlgorithm": "MD5",
  "fileDigestValue": "...",
  "taskId": 1024,
  "strategy": 0,
  "packageType": "FULL",
  "downloadToken": "xxx",
  "currentVersion": "2.0.0"
}
```

**上行 progress payload（平铺 JSON）**：

```json
{ "step": "downloading", "percent": 42, "version": "2.1.0", "taskId": 1024 }
```

`step` 枚举：`version_report`（启动版本上报，必带 currentVersion）/ `downloading` / `verifying` / `installing` / `done`（带 result=SUCCESS）/ `failed`（带 result=FAILED + errorMsg）。
完整字段表、各 step 示例、下载接口 HTTP 语义（200/206/403/404/502）与联调步骤见 **`yudao-module-iot/ANDROID_OTA.md`**（契约真源）。

## 四、客户端库选型

| 库 | 建议 |
|:--|:--|
| **Eclipse Paho 纯 Java 客户端**（`org.eclipse.paho.client.mqttv3:1.2.5`） | 推荐，轻量够用；ws 握手自带 mqtt 子协议。需自己包一个 Android 前台 Service 管理生命周期 |
| HiveMQ MQTT Client | 备选，活跃维护、支持 MQTT 5.0，API 更现代 |

**坑位提醒**：EMQX 官方 Android 教程（2020 年）使用的 `org.eclipse.paho.android.service:paho-mqtt-android` **已归档停止维护**（Android 12+ 前台服务限制下有兼容问题），不要直接照抄教程的依赖，用上面的纯 Java 客户端替代。

## 五、最小连接示例（Kotlin + Paho）

```kotlin
// build.gradle: implementation("org.eclipse.paho:org.eclipse.paho.client.mqttv3:1.2.5")

val deviceName = "（建档下发的设备标识）"
val client = MqttAsyncClient(
    "tcp://example.invalid:8270",   // 公网首选 TCP（NPS→EMQX 1883）；WSS 备选 "wss://example.invalid/guard-mqtt/mqtt"；内网调试 "tcp://192.168.11.243:1883"
    "guardHub-$deviceName",
    MqttDefaultFilePersistence(context.cacheDir.resolve("mqtt").absolutePath)
)

val options = MqttConnectOptions().apply {
    isCleanSession = false
    keepAliveInterval = 60
    connectionTimeout = 15
    isAutomaticReconnect = true   // 断线自动重连（重连成功后需手动重新订阅）
}

client.setCallback(object : MqttCallbackExtended {
    override fun connectComplete(reconnect: Boolean, serverURI: String?) {
        if (reconnect) {  // 重连后重订阅（稳妥）
            client.subscribe("android/ota/$deviceName/upgrade", 1)
        }
    }
    override fun messageArrived(topic: String?, message: MqttMessage?) {
        // 解析 upgrade 指令 → 下载/安装 → 向 android/ota/$deviceName/progress 上报进度
    }
    override fun connectionLost(cause: Throwable?) { /* 自动重连兜底，记录日志 */ }
    override fun deliveryComplete(token: IMqttDeliveryToken?) {}
})

client.connect(options)
```

App 侧建议：连接放**前台 Service**（保活与 Android 后台限制）、下载用 OkHttp/Retrofit 走既有 HTTP 栈（URL 即指令里的 fileUrl，已自带 token），MQTT 承担「升级指令下发 + 版本上报 + 进度上报」。

## 六、调试方法

用 EMQX 官方客户端 **MQTTX**（https://mqttx.app，有桌面版）模拟另一端联调：

1. 新建连接，地址填 `tcp://example.invalid:8270`（公网首选；内网调试可用 `tcp://192.168.11.243:1883`，WSS 备选 `wss://example.invalid/guard-mqtt/mqtt` 会自动带子协议）
2. 订阅 `android/ota/{deviceKey}/upgrade`；先向 progress topic 发 `{"step":"version_report","currentVersion":"1.0.0"}` 触发服务端版本比对，落后即可收到指令
3. 向 `android/ota/{deviceKey}/progress` 发布 JSON，模拟 App 上报进度
4. Dashboard（EMQX 管理台）：`http://192.168.11.243:18083`，可看在线客户端与 topic 流量（仅内网访问）

## 七、变更预告（提前留好适配位）

| 事项 | 影响 | 适配方式 |
|:--|:--|:--|
| 开启 MQTT 认证（正式上线前，一机一密） | 连接需要账号 | `MqttConnectOptions.userName / password` 传入建档下发值，**URL/topic 不变** |
| SSL 加密 | 明文改加密 | 测试 wss443 已可用（2026-11-18 验稳）；TCP 入口如启加密改 `ssl://` 前缀（端口按生产规划），**其余不变** |
| deviceName 规则定案 | clientId/topic 拼接值 | 只影响 `{deviceName}` 的取值来源（建档下发），格式不变 |

## 八、背景资料（建议阅读）

- **MQTT 协议通识**（用户指定的主参考）：https://www.emqx.com/zh/mqtt-guide#mqtt-advanced
  重点读这几篇：QoS 等级与去重、Keep Alive 心跳机制、Clean Session 会话保持、遗嘱消息（LWT）、主题通配符（`+`/`#`）
- **Android Kotlin 连接 MQTT**（官方教程，连库部分注意第四节坑位提醒）：https://www.emqx.com/zh/blog/android-connects-mqtt-using-kotlin
- MQTT over WebSocket 概念：https://www.emqx.com/zh/blog/mqtt-over-websocket

## 九、实时数据订阅（中控屏展示，2026-11-10 设计定案 D14）

中控屏幕展示设备实时体征 = **同一条 MQTT 连接再订阅数据 topic**，不用另建连接：

| 项 | 值 |
|:--|:--|
| topic | `guard/realtime/v1/{deviceId}`（每台设备一个；H1 接口返回的 `mqttTopic` 字段直接用，零拼接） |
| QoS | 0（实时帧丢帧可容忍；冷启动展示靠 H1 `metrics` 快照兑底） |
| payload | 与小程序实时帧同构（JSON，含 tenantId/deviceId + 指标字段），Android 按 deviceId 分发 UI |
| 发布源 | IoT `EmqxRealtimePublisher` 已在测试环境运行（IoT 采集三方设备→双发 Redis+EMQX），中控现在订阅就能收到真实数据 |

接入示例（在 §五 连接骨架上追加）：

```kotlin
// H1 返回设备列表后：
val topics = devices.map { it.mqttTopic }.toTypedArray()
client.subscribe(topics, IntArray(topics.size) { 1 })  // 或统一 QoS 0

// messageArrived 里按 topic 尾部 deviceId 分发：
override fun messageArrived(topic: String?, message: MqttMessage?) {
    val deviceId = topic?.removePrefix("guard/realtime/v1/")
    // 解析 JSON 帧更新对应设备的 UI（心率/呼吸/体动等，字段与小程序同构）
}
```

断线重连后：与 OTA 订阅一起重新 subscribe（`connectComplete(reconnect=true)` 里重订全部 topic）。

## 十、中控 HTTP 接口（2026-11-10 已落地，配合 §九 使用）

**全程无登录**：不带会员 token、不带 tenant-id 头，身份只有一个请求头 `X-Hub-Id`（本机 XXSH 编号）。开机流程：

```
读本机 XXSH → GET /devices 拿设备列表(mqttTopic/metrics) → MQTT 订阅实时数据
             → 需要时 GET /history 看检测记录(reportUrl 用 WebView 打开)
             → 屏上按钮调 POST /quick-check/start 发起检测
```

统一前缀 `/app-api/guard/hub`，返回 `CommonResult {code:0,msg:"",data:...}`，ID 字符串、时间 epoch 毫秒、缺失 null：

| 方法 | 路径 | 请求头 | 入参 | 返回 data 要点 |
|:--|:--|:--|:--|:--|
| GET | `/devices` | `X-Hub-Id` | — | `hub` + `subjects[]`（subjectId/name）+ 每对象 `devices[]`：deviceId/name/deviceType/state/serialNo/quickCheckSupported/metrics（最新快照）/**mqttTopic**/monitoring/available |
| GET | `/subjects` | `X-Hub-Id` | — | `hub` + `subjects[]`（subjectId/name，分组切换用） |
| GET | `/history` | `X-Hub-Id` | query: deviceId、pageNo(默1)、pageSize(默20，上限100) | `list[]`（sessionId/deviceId/serialNo/reportId/startStatus/reportStatus/lifecycleStatus/displayState/version/createdAt/reportUrl）+ `total`；**设备维度不限发起人** |
| POST | `/quick-check/start` | `X-Hub-Id` + `X-Request-Id`（1-64位字母数字及`_.:-`，幂等键） | body: `{"deviceId":91}` | 会话状态（同 status 返回） |
| GET | `/quick-check/status` | `X-Hub-Id` | query: sessionId | 会话状态 |
| POST | `/quick-check/stop` | `X-Hub-Id` | body: `{"sessionId":"32位hex","version":当前版本}` | 会话状态（version 不匹配 →409） |

错误口径：`X-Hub-Id` 未建档/未填 → 401；设备不在本主控名下 → 403；状态冲突/重复启动 → 409。start 的 `X-Request-Id` 重发返回原会话不重复下发（与小程序同款幂等）。轮询 status 获取报告就绪（与小程序同口径，演示期无推送）。

请求示例（OkHttp 任何 HTTP 库均可）：

```kotlin
// GET /app-api/guard/hub/devices
val request = Request.Builder()
    .url("https://example.invalid/app-api/guard/hub/devices")
    .header("X-Hub-Id", "XXSH2026110001")
    .build()
```

---

*本文档由后端维护（真源）；Obsidian 需求库镜像：`raw/sources/需求文档/小享守护/android/01_中控App对接说明.md`，更新契约时两侧同步。连接通道、topic 规范、productKey 于 2026-11-10 定案（需求登记 D13）；实时数据订阅与中控 HTTP 接口于 2026-11-10 定案并落地（D14，需求登记 12：后端 H1–H7 已实施并验收，单测 51/51 绿，P1 租户头已修 2026-11-18）。连接入口 2026-11-18 更新：公网首选 TCP `tcp://example.invalid:8270`（NPS→1883），WSS 备选 `wss://example.invalid/guard-mqtt/mqtt`（P2 长连接已修稳）。OTA 契约于 2026-11-11 随后端落地更新为最终版：topic 改 `android/ota/{deviceKey}/...`、payload 平铺 JSON、version_report 版本上报、token 24h 续期，契约真源 `yudao-module-iot/ANDROID_OTA.md`。*
