# Android OTA 对接文档（服务端契约）

> 面向 Android 中控端同事。本文描述服务端（iot-server）与 Android 设备之间的 MQTT 升级契约、HTTP 下载接口与联调步骤。
> 服务端实现位于 `yudao-module-iot-server` 的 `service/ota/android/` 包，P0 为全量包闭环，P1 差分字段已预留。

## 1. 整体链路

```
Android 设备                    服务端(iot-server)                 EMQX(192.168.11.243)
    |                                 |                                  |
    |--- 连接 MQTT(公网 TCP 8270) --->|                                  |
    |--- version_report(启动必查) ---->|-> 版本比对 -> 有更新则自动建任务     |
    |                                 |-> 富化指令(token/strategy/taskId) |
    |<---------- upgrade 下行指令(QoS1) -----------------------------------|<- 服务端 publish
    |--- HTTP GET 下载(支持 Range 断点续传) -->| /v2-pass/iot/ota/download  |
    |--- downloading/verifying/installing -->| progress 上行(QoS1)         |
    |--- done(SUCCESS) / failed(FAILED) ----->| 状态机回写、设备固件字段更新  |
```

- 三个触发时机：**设备启动必查**（version_report）、**每 24h 定时比对**（服务端主动下发，无需设备配合）、**管理端建任务即时推送**。
- 设备上报 `version_report` 同时会被服务端记为**设备上线**（复用现有状态链路），无需额外上线协议。

## 2. 测试环境信息

| 项 | 值 |
|---|---|
| EMQX Broker（内网调试兜底） | `tcp://192.168.11.243:1883`（匿名，无需用户名密码；仅本地联调，不进正式公网口径） |
| Android 公网入口（首选 TCP） | `tcp://example.invalid:8270`（NPS 穿透→243:1883，不经 APISIX；2026-11-18 定案，OTA + 实时订阅共用） |
| Android 公网入口（WSS 备选） | `wss://example.invalid/guard-mqtt/mqtt`（APISIX→EMQX 8083；2026-11-18 P2 修复后长连接稳，连同一 Broker） |
| 服务端 MQTT clientId | `iot-android-ota-xxxxxxxx`（运维排查时识别服务端连接用，设备端 clientId 请勿使用该前缀） |
| 下载接口 | `http(s)://{host}/v2-pass/iot/ota/download?token=...`（实际地址见下行指令的 `fileUrl`） |

各连接方式的 topic 完全一致（公网入口只是连接代理，不改 topic）。

## 3. 设备身份约定

- `deviceKey` = 平台 `iot_device.deviceName`（**产品内唯一**），由管理端创建设备时指定，联调前向服务端确认。
- 所有 Android 中控设备归属同一个产品（「Android 中控」产品），服务端按 `productKey + deviceKey` 定位设备与租户。
- 设备无需在消息里带 productKey / token / 租户信息，topic 中的 deviceKey 即身份。

## 4. MQTT Topic 契约

| 方向 | Topic | QoS | 说明 |
|---|---|---|---|
| 下行（服务端→设备） | `android/ota/{deviceKey}/upgrade` | 1 | 服务端 publish，设备订阅 |
| 上行（设备→服务端） | `android/ota/{deviceKey}/progress` | 1 | 设备 publish，服务端订阅 `android/ota/+/progress` |

- 服务端 topicPrefix 默认为空，即上述 topic；若服务端配置了前缀则整体加前缀，联调时确认。
- **不要发 retained 消息**（服务端会直接丢弃 retained 上行消息）。
- 单条消息体请勿超过 64KB。
- 服务端 cleanSession=true 不保留会话：设备离线期间的 upgrade 指令不会补投，重新上线后发 `version_report` 即可重新触发。

## 5. 下行 upgrade 指令（payload JSON）

```json
{
  "version": "2.1.0",
  "fileUrl": "https://example.invalid/v2-pass/iot/ota/download?token=d41d8cd98f00b204e9800998ecf8427e",
  "fileSize": 20971520,
  "fileDigestAlgorithm": "MD5",
  "fileDigestValue": "5d41402abc4b2a76b9719d911017c592",
  "taskId": 1024,
  "strategy": 0,
  "packageType": "FULL",
  "downloadToken": "d41d8cd98f00b204e9800998ecf8427e",
  "currentVersion": "2.0.0"
}
```

| 字段 | 类型 | 必有 | 说明 |
|---|---|---|---|
| version | string | 是 | 目标固件版本号，进度上报时**回显**该值 |
| fileUrl | string | 是 | 下载地址（v2-pass 免登录端点，已带 token） |
| fileSize | long | 是 | 文件字节数，用于下载进度与空间预检 |
| fileDigestAlgorithm | string | 视固件登记 | 摘要算法（如 MD5/SHA256） |
| fileDigestValue | string | 视固件登记 | 全量文件摘要值 |
| taskId | long | 否 | OTA 任务编号，进度上报时**回显**；管理端手动建任务必有，异常场景可能缺失 |
| strategy | int | 是 | 0=可选升级（提醒用户确认）、1=强制升级（静默执行） |
| packageType | string | 是 | P0 恒为 `FULL`（全量包） |
| downloadToken | string | 是 | 下载令牌（与 fileUrl 中 token 相同，单独透出备用） |
| currentVersion | string | 否 | 服务端记录的设备当前版本，供参考 |
| baseVersion / patchUrl / patchSize / patchDigest | — | 否 | P1 差分预留，P0 不下发；解析时请做空安全处理 |

## 6. 上行 progress 上报（payload JSON）

| 字段 | 类型 | 必有 | 说明 |
|---|---|---|---|
| step | string | 是 | `version_report` \| `downloading` \| `verifying` \| `installing` \| `done` \| `failed` |
| percent | int | 否 | 0-100（服务端会收敛边界） |
| version | string | 建议带 | 目标固件版本（回显下行指令）；**与 taskId 至少带一个**（服务端定位升级记录用，优先 version） |
| currentVersion | string | version_report 必带 | 设备当前实际版本 |
| result | string | done/failed 时带 | `SUCCESS` / `FAILED`（大小写不敏感） |
| errorMsg | string | failed 时带 | 失败原因（会记录到升级记录，便于排查） |
| taskId | long | 建议带 | 回显下行指令 |

各 step 示例：

```json
// 1. 启动必查（连上 MQTT 后立刻发，服务端比对版本，有更新会收到 upgrade）
{"step":"version_report","currentVersion":"2.0.0"}

// 2. 下载中（可多次上报，percent 递增）
{"step":"downloading","percent":35,"version":"2.1.0","taskId":1024}

// 3. 校验中（下载完成，校验摘要）
{"step":"verifying","percent":100,"version":"2.1.0","taskId":1024}

// 4. 安装中
{"step":"installing","percent":100,"version":"2.1.0","taskId":1024}

// 5. 成功（服务端回写设备固件记录并聚合任务状态）
{"step":"done","percent":100,"version":"2.1.0","result":"SUCCESS","currentVersion":"2.1.0","taskId":1024}

// 6. 失败
{"step":"failed","percent":40,"version":"2.1.0","result":"FAILED","errorMsg":"download timeout","taskId":1024}
```

服务端状态映射：`done`→成功(30)、`failed`→失败(40)、`downloading/verifying/installing`→升级中(20)。`done` 时 percent 强制记为 100。无法识别的 step 消息会被忽略。

## 7. HTTP 下载接口

```
GET /v2-pass/iot/ota/download?token={downloadToken}
```

- 免登录、免租户头；`token` 即下行指令中的 `downloadToken`。
- **支持 Range 断点续传**：带 `Range: bytes={offset}-` 请求头，命中返回 `206 Partial Content` 与 `Content-Range`。
- 响应头包含 `Content-Type`、`Content-Length`、`Content-Range`、`Accept-Ranges`，以及 `Content-MD5`（全量包摘要值，Range 分片时仅供参考，**完整下载后再做摘要校验**）。
- Token 有效期默认 24 小时，**每次校验自动续期**（断点续传期间多次请求不会中途失效；不是一次性焚毁）。

| HTTP 状态 | 含义 | 设备处理建议 |
|---|---|---|
| 200 / 206 | 正常 / 断点分片 | 正常读取流 |
| 403 | token 无效或过期（JSON `{"code":403,"msg":"...","data":null}`） | 重新发 `version_report` 换取新指令 |
| 404 | 固件记录不存在 | 同上，并记录错误日志 |
| 502 | 服务端拉取固件文件失败 | 退避重试（如 30s），多次失败后报 `failed` |

> 服务端默认 `proxy` 模式流式转发文件；若配置 `redirect` 模式则返回 302 跳转固件原始地址（同样直接 GET 即可）。

## 8. 完整升级时序（设备端视角）

1. 连接 MQTT（两种入口任选），订阅 `android/ota/{deviceKey}/upgrade`（QoS1）。
2. 发布 `version_report`（带 currentVersion）→ 同时完成设备上线与版本检查。
3. 若有更新，收到 `upgrade` 指令：
   - `strategy=0`：弹提醒，用户确认后继续；用户拒绝则忽略本次（服务端 24h 后会再评估）。
   - `strategy=1`：直接升级。
4. 下载 `fileUrl`（支持断点续传，建议失败重试 3 次、退避 30s）。
5. 依次上报 `downloading`（可多次）→ `verifying`（校验摘要）→ `installing`。
6. 安装成功：上报 `done` + `result=SUCCESS` + `version`；失败：上报 `failed` + `result=FAILED` + `errorMsg`。
7. 失败后可重新发 `version_report`，服务端重新评估并可能再次下发。

## 9. 安装与异常处理建议

- **摘要校验**：完整下载后按 `fileDigestAlgorithm`/`fileDigestValue` 校验（响应头 `Content-MD5` 仅为参考，勿只依赖它）。
- **原子安装**：建议下载到独立目录（或 A/B 分区），校验通过后再触发安装，避免半包替换导致中控变砖。
- **升级期间心跳**：升级中设备仍在 MQTT 会话内，无需断开；安装重启后重连并先发 `version_report`（服务端据此回写后的版本确认闭环）。
- **重启恢复**：若下载/安装中断电，重启后发 `version_report`，服务端发现设备仍在升级记录中不会重复建任务，设备重新走下载（断点续传可复用未过期 token）。
- **currentVersion 语义**：设备实际运行版本。服务端 P0 比对口径以平台登记的设备固件记录为准（升级成功自动回写），currentVersion 主要用于日志与人工核对；**降级需求需管理端手工建任务**。

## 10. 联调步骤（MQTTX 模拟设备）

前置：服务端已完成 SQL（`ota-android-mysql57.sql`）、创建「Android 中控」产品与测试设备、配置 `productKey` 与 `publicBaseUrl` 并重启（详见服务端集成说明）。

1. MQTTX 新建连接：`tcp://192.168.11.243:1883`，匿名，clientId 任意（勿用 `iot-android-ota-` 前缀）。
2. 订阅：`android/ota/{deviceKey}/upgrade`（QoS1）。
3. 发布 `android/ota/{deviceKey}/progress`：`{"step":"version_report","currentVersion":"1.0.0"}`。
4. 预期：服务端日志出现 `[handleVersionReport]`，若版本落后则 MQTTX 收到 `upgrade` 指令（含 token）。
5. 浏览器/curl 下载 `fileUrl`；再用 `Range: bytes=1024-` 验证 206 与 `Content-Range`。
6. 依次发送第 6 节的 `downloading/verifying/installing/done` 示例。
7. 验证：管理端 OTA 任务记录状态流转 PENDING→已推送→升级中→成功；设备详情固件字段回写为目标版本。

## 11. 服务端配置参考（联调时确认）

```yaml
yudao:
  iot:
    ota:
      enabled: true                    # 总开关（false 时 MQTT 桥与定时比对不启动）
      mqtt:
        broker-uri: tcp://192.168.11.243:1883
        username:                      # 匿名留空
        password:
        topic-prefix:                  # 默认空，即 android/ota/...
      android:
        product-key: <Android中控产品的 productKey>   # 必填，收敛 deviceKey 命名空间
        server-id: android-ota         # 服务端消息路由标识，一般不改
      download:
        mode: proxy                    # proxy=流式转发(默认) | redirect=302
        public-base-url: https://example.invalid  # 对外可达地址，组装 fileUrl；空则回退固件原始地址
        token-ttl-hours: 24
      check:
        enabled: true
        interval-seconds: 86400        # 定时比对间隔（秒）
```

配置位置：集成模式 `yudao-server/src/main/resources/application-local.yaml`；独立模式 `yudao-module-iot-server` 同名文件。

## 12. 安全边界与已知限制

- 测试 EMQX 匿名放行，OTA topic 当前可被任意订阅/伪造上行；下载侧由 downloadToken 保证。**公网上线前必须给 EMQX 配置内置数据库认证**（另行任务，设备端预留 username/password 配置位即可）。
- `version` 比对口径为固件记录（id 最新者优先），不做语义化版本比较。
- 同一设备同时只会有一条进行中的升级记录（服务端防重复建任务）。
- `/v2-pass/iot/ota/download` 是网关唯一放行的免登录路径，设备端不要尝试调用其他管理端接口。

## 13. P1 差分预留（本期不实现，字段先对齐）

- `packageType=PATCH` 时将额外携带 `baseVersion/patchUrl/patchSize/patchDigest`。
- 匹配规则：设备当前版本 == `baseVersion` → 下发 PATCH（同时带全量 `fileUrl` 供合成失败回退）；否则 FULL。
- 设备端实现 bsdiff 合成；合成失败自动回退全量包安装。
