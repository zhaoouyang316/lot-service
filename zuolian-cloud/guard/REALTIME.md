# 小程序端实时数据展示

更新2026-11-07（新增守护主页多设备订阅）。状态：实施中，不能据本文认定已完成真实联调。

## 本轮范围

先打通已登记三方设备的MQTT → 本实例内存设备名单 → WebSocket → 已授权小程序设备详情。取消对reportId/固定体征字段的整条拒收；保留租户、连接、设备归属、载荷大小和JSON基本边界。未知设备不自动创建，不入库、不推送。

## 数据流

数据库是设备配置事实源。启动加载deviceType=3设备，以tenantId+connectionId+externalDeviceId为键，保存平台deviceId/productId。后台新增、删除、修改及批量变更在事务提交后发Redis通知；各实例收到后刷新名单。定期全量对账弥补Redis Pub/Sub断线漏消息；快照原子替换，删除不删历史。

收到MQTT后查内存名单。命中才发布实时消息：serverDeviceId、supplierDeviceId、productId、msgType、receivedAt、sourceTimestamp（可空）、payload原字段、reportId（可空）、消息ID。不能将收到消息宣称为TDengine写入成功。现有历史入库独立保留，不能因历史转换失败吞掉实时消息。

## 前端与权限

会员沿原登录。连接前/订阅时校验设备授权，不能凭知道供应商设备号订阅；只推送已订阅设备，连接与订阅绑定会员/租户。撤销授权、删除设备后停止推送。鉴权凭据不放URL、日志或文档；微信使用wss且需配置合法域名，开发H5可本机ws。

详情页打开后连接并订阅当前平台deviceId；按实际payload展示心率、呼吸、体动，未知字段可保留；缺值不造0、不造进度、不造报告。离开页面取消订阅并关闭自己的连接；断线退避重连并重新鉴权。实时值不依赖反复查询TDengine；首次快照/历史/报告继续HTTP，不轮询HTTP冒充推送。快检的notice/reportId关联规则不受普通消息宽松接收影响。

## 部署和性能

IoT采集与Guard小程序会话可能跨进程，不能用Spring本地事件替代跨服务传输。复用Redis作为实时分发总线（瞬时发布，不是逐条写最新值缓存）；无查看者不做无效客户端广播。各进程只向本地匹配且已授权的WebSocket会话推送，限制消息大小、订阅数和慢连接缓冲。内存名单不等于会员授权缓存，授权须单独可靠复核。

本轮不全局删除原框架Redis最新属性更新，避免破坏普通设备、后台物模型查询和现有HTTP接口。是否移除三方设备最新属性缓存属于后续单独迁移；当前新实时展示不依赖它。Redis既有锁/租约/恢复任务保留。

## 验收

覆盖名单启动恢复/新增删除/未知设备隔离、缺reportId和未知字段接收、跨租户及未授权订阅拒绝、按设备定向推送、退出清理、断线重连。模拟消息测试不能写成真实供应商已联调；后端由用户IDEA启动重启，助手不占用48080或终止用户进程。

## 待补充实施记录

完成后补充真实路径、消息协议、代码文件、测试结果和实际待验证事项。


## 本轮已落地的代码与真实协议

### 已实现范围

1. `IotRegisteredDeviceRealtime`：启动全量加载三方设备，按租户+连接+供应商设备号建立原子内存快照；三方设备新增/修改/删除/批量删除后通知，Spring事务中等提交后执行。30秒定时对账，快照超过60秒未成功刷新时暂停准入。
2. 新实时入口在原固定字段转换之前执行，未知设备直接忽略且不自动注册。消息顶层deviceId必须与该订阅设备一致；只保留JSON、大小及设备归属边界。缺reportId、timestamp或只有新字段仍可发布原始JSON。
3. 已知旧属性转换不再因缺reportId、缺采集时间或未知状态整条抛错；缺时间时仅用接收时间索引，不伪造sourceTimestamp字段。仍不把任意字符串强转为数值。
4. `GuardRealtimeSocket`：跨进程订阅Redis实时频道，按本实例已授权WebSocket会话定向分发。订阅设备名单和会员权限是两套内存数据，不能相互替代。
5. uni-app设备详情：三方设备首次HTTP读取详情后建立专用SocketTask，收到消息更新心率/呼吸/体动/进度；保留0与null区别，非数值不覆盖既有指标；离开页面关闭自己的连接。原生设备维持既有读取方式，本轮不修改其他类型协议。

### 接口

- `POST /app-api/guard/device/realtime-ticket`：原会员登录鉴权。请求JSON两种形态：单设备 `{"deviceId":91}`（设备详情页沿用，兼容不变）；多设备 `{"deviceIds":[92,93]}`（2026-11-07 守护主页一次订阅全部可见设备，1~20台，发放时逐台校验授权，deviceIds 优先于 deviceId）。只可获取本人当前有权设备的凭证。
- 返回 `{"code":0,"data":{"ticket":"一次性随机凭证","path":"/guard-ws/connect"}}`。凭证30秒有效、消费后即删除，不放URL或日志。
- WebSocket：`wss://example.invalid/guard-ws/connect`（本地HTTP环境可ws）。2026-11-09定版为独立 /guard-ws/* 前缀（APISIX 单独配置长连接路由）：不在 /admin-api、/app-api 前缀下，租户/安全 API 过滤器不会拦截握手，宿主无需 tenant ignore-urls；Spring Security 仅 permitAll 握手。租户与会员身份仍从服务端凭证取得，不信任消息自行声明。握手本身不产生数据权限，10秒内必须用首帧验证凭证，否则关闭。
- 首帧：`{"type":"subscribe","ticket":"上一步返回的凭证"}`。
- 成功：`{"type":"subscribed"}`。
- 心跳：客户端每20秒发送`{"type":"ping"}`，服务端回复`{"type":"pong"}`。
- 单设备连接只关联一台设备，切换设备关闭旧连接并重新获取凭证。多设备连接（2026-11-07）绑定一个设备集合，仅推送集合内设备；已认证连接收到新 subscribe 帧会合并新凭证的设备集（幂等追加）。授权对账按 tenant:member:device 三元组逐台过滤，设备失权即移出集合，集合清空才断开。连接生命周期 2026-11-10 由5分钟放宽为默认30分钟（guard.device.ws-max-session-ms 可配，降低小程序重连频率）；到期后重新获取凭证连接，重新验证登录与授权。授权撤销仍由5秒对账兜底踢除，与生命周期长短无关。

实时帧结构示例（非实测数据）：

```json
{
  "type":"device-data",
  "data":{
    "tenantId":1,
    "connectionId":5,
    "deviceId":"91",
    "productId":"31",
    "supplierDeviceId":"612219200275",
    "receivedAt":1793750400000,
    "messageId":"随机消息标识",
    "message":{
      "deviceId":"612219200275",
      "msgType":"VITAL_DATA",
      "payload":{"heartRate":72,"breathRate":17,"bodyMontion":0,"vendorExtra":"原样保留"}
    }
  }
}
```

前端使用外层平台deviceId筛选当前设备，指标读取message.payload；reportId不是普通数据接收前提。收到帧不代表TD写入成功或快检完成。

### Redis的职责

- `iot:registered-device:changed:v1`：设备配置变更通知，消费者从已提交数据库重建名单；通知不携带凭据。
- `iot:registered-device:realtime:v1`：瞬时实时帧跨进程分发；不会为每条实时帧新增一个“最新体征”Redis键。
- `guard:realtime:access-changed:v1`：授权变更通知。权限快照每5秒对账，刷新失败立即停止推送；超过10秒未刷新也停止。正常撤销通知到达后关闭无权连接，漏通知时由下一轮对账生效，并非承诺跨进程零延迟。
- 一次性短期WebSocket凭证也由Redis保存，以支持多实例握手；它不是体征缓存。
- 既有IoT去重/锁/采集恢复/历史属性缓存保留；当前采集器的产品与连接启停核验仍沿原实现。本次不是宣称所有消息处理只做一次内存访问。

### 部署与实测步骤

1. 先满足前一版设备App接口的启用条件：Guard六张表及原Inbox/交互表、guard.device.enabled=true、供应商配置、IoT内部调用配置、会员的设备授权。详见 [[../../需求文档/小享守护/后端/04_设备接口开发与联调说明]]。
2. IoT宿主与Guard宿主使用同一Redis实例、网络及上述频道；采集单一执行权保留。集成/组合模式也经过相同Redis分发，不依赖本地Spring事件。
3. APISIX添加或确认`/guard-ws/*`路由到Guard宿主，开启enable_websocket（2026-11-09定版，用户自行配置）；该路径不在 /app-api 前缀下，与REST路由互不干扰，网关模式下也不被既有路由覆盖。REST的/app-api/guard/**继续指向同一Guard宿主。需要供应商推送已经到达，不因打开页面而启动监测。
4. 微信后台配置该域名为合法socket域名，使用有效TLS证书；HBuilderX重新编译。必要时通过SHOPRO_GUARD_WEBSOCKET_URL指定完整ws/wss地址，不附加Token查询参数。
5. 用户在IDEA重启后端。小程序用已分配会员登录，进入具体三方设备详情，先看到“实时连接已建立”，下一条实际MQTT到来后看到“实时数据已更新”。退出后不应继续收到该页更新；删除或撤销授权后验证停止。
6. 本次没有启动真实测量、没有发布伪造消息到实际供应商Topic，也没有自动改APISIX线上路由或替用户重启后端。

### 本轮边界与后续事项

本轮先实现实时展示最小流程。未知字段完整保留在实时信封中，但Redis Pub/Sub本身不持久化。所有原始JSON完整持久化到TD、按未知字段自动扩展物模型和表结构、历史最新值查询迁移，并未在本轮实现；原有已知物模型历史入库仍沿既有链路。不能据“实时推送已送出”认定上述改造已完成。

### 验证

后端45项相关测试通过，包含新增设备名单5项、Guard会话与WebSocket授权10项，以及原监测/分类模板/订阅恢复测试。前端SocketTask模拟验证URL不带凭据、首帧订阅、设备隔离、体动0、重连换凭证、退出清理。真实供应商→实际Redis→微信真机仍待用户重启并使用已授权会员验收。编译/打包结果记录在交付说明，不替代真实环境验收。


交付校验：集成yudao-server、组合iot-guard-server打包通过；H5与微信小程序官方编译通过。原项目3项鸿蒙兼容提示仍在，未做真机全平台验收。浏览器8770预览已同步最新编译产物。


## 最新联调顺序：先登录获取会员ID

用户确认尚未分配设备，先实现登录以取得标识。已接入“我的”真实登录及会员ID复制，操作说明见 [[../../需求文档/小享守护/前端/27_真实登录与会员标识]]。后续顺序为：小程序登录→取得memberId→后台授权设备→用户IDEA重启并确认WebSocket路由→设备详情接收真实推送。当前不应声称真实账号/真实供应商全链路已验收。

## 守护主页多设备订阅（2026-11-07）

- 后端：`GuardRealtimeSocket.ticket(tenant,member,List<Long> devices)` 多设备凭证（每台发放时校验授权，Redis 绑定 tenant/member/devices，30秒一次性）；客户端标识从 tenant:member:device 三元组改为 tenant:member + 设备集合。`AppGuardDeviceController` 的 Ticket record 接受 deviceIds（数组优先）或 deviceId（单值兼容）。
- App 数据源：`GET /app-api/guard/device/page` 返回会员可见设备（快照含 hubDeviceId/subjectName），即「守护对象→主控→关联设备」的授权展开；`GET /app-api/guard/subject/my-list` 返回补 hubDeviceId 字段。
- 前端：`sheep/guard/home-realtime.js` 的 subscribeDevices(deviceIds,onData,onState) 一条 SocketTask 订阅全部可见设备（1~20台）；断线退避重连并重新取凭证。守护主页 `pages/guard/home/index.vue` 设备列表就绪后启动订阅，设备集合签名变化才重建连接（onShow 重进不重连）；实时帧按外层平台 deviceId 定位设备更新心率/呼吸/体动与上报时间并重建守护对象分组；onHide/onUnload 关闭连接。后台绑定/授权新设备后回到守护主页即可见（onShow 重拉分页），无需手动刷新。
- 待用户验收：IDEA 重启后端（yudao-server 启动配置）后，守护主页打开应看到「实时连接已建立」，MQTT 上报到达时「最近记录」心率/呼吸/体动自动刷新（四格＝心率/呼吸频率/体动/最近上报，2026-11-07 按物模型模板字段拍板，见 IoT 快照 templateKey）。
