# Guard 模块

> 2026-10-28命名更新：原guardian模块统一改名为guard，目录guard/guard-api和guard/guard-server，Java包module.guard，配置前缀guard.*，独立服务名guard-server。小享守护后端业务集中在该模块，其他模块通过guard-api契约调用。
>
> 免用户登录业务使用/v2-pass/guard/...，APISIX原样转发http://192.168.11.40:48080；配置见[APISIX路由](config/apisix-guard-public-route.json)及[回调说明](CALLBACKS.md)。无需重写路径。当前仅GET /v2-pass/guard/test/ping和显式启用的两个POST回调可匿名访问；回调另校验令牌，不全局放行整个前缀。
>
> 旧私有配置保留为忽略备份，新配置为根目录.guard-local.properties、.guard-device275.properties，键使用guard.*。数据库旧表如已存在需按一次性迁移脚本改名，未改动任何真实数据库。旧路径不再作为兼容别名。外部Nacos配置/IDEA启动参数需同步改为guard命名；未执行远端部署或修改APISIX。


本模块为小享守护与中物云三方平台建立独立边界，当前交付为可运行框架与连通性诊断，不包含真实检测指令、报告持久化或 MQTT 业务订阅。

## 1. 工程结构与约束

```text
guard/
├─ guard-api/                 跨模块 API、可序列化 DTO、常量
├─ guard-server/
│  ├─ cn.iocoder.yudao.guard/  独立启动入口与独立 RPC 装配
│  ├─ module.guard/
│  │  ├─ api/                    API 本地 / HTTP 实现
│  │  ├─ controller/admin/       管理端诊断入口
│  │  ├─ service/                业务编排与方法级权限
│  │  └─ framework/              中物云配置、HTTP/MQTT 适配和安全策略
│  └─ src/test/                  模拟单测、实际 Web 启动与显式真实连通性测试
└─ config/guard-local.properties.example
```

- 模块名 guard；独立服务名 guard-server；跨模块仅依赖 guard-api。
- 根 POM 已登记模块，yudao-server 已引入 guard-server 的普通主产物。当前诊断 API 实现默认不装配；业务模块不要在未显式启用时注入该预留接口。
- 独立入口不在聚合应用扫描的 module 包内，独立 RPC 配置也不会混入单体。
- 沿用工程 BOM 与 Java 17 编译目标，可在目标 JDK 21 环境另行验收；没有擅自升级框架。
- 当前不引入数据库、Redis、Kafka、ClickHouse。诊断结果不是可靠业务任务，也不使用内存事件冒充持久化消息。
- guard-server 的 RPC starter 为 optional，Nacos starter 仅在 guard-cloud Maven Profile 下且为 optional；新模块不把它们作为必需依赖传入单体。
- 新模块资源使用 guard*.yaml，不新增会抢占聚合配置的 application.yaml。

依据：用户指定的 Obsidian 三方API.md、单体框架约束、单体启动、打包部署、单体框架切换微服务和 mysql版本切换。路由约束.md 当次读取为空，路由采用本地工程实际规则。

## 2. 测试接口

### 免登录本地自检（2026-10-28 新增）

```http
GET /v2-pass/guard/test/ping
```

不需要 Token，不读取测试凭证，也不连接中物云、MQTT 或数据库。单体已为这个精确路径配置租户忽略，无需 tenant-id；不会放行其他业务路径。用于验证应用启动、HTTP 路由和响应；不能据此判定供应商连接成功。

独立服务示例：`http://localhost:48090/v2-pass/guard/test/ping`。单体使用 yudao-server 的实际端口。经 APISIX 应用前缀访问时为 `/v2-pass/guard/test/ping`。

返回：

```json
{"code":0,"data":{"service":"guard-server","status":"UP"},"msg":""}
```

msg 字段以框架实际输出为准。仅指定 GET 使用 @PermitAll；POST 及下面原有的连接诊断接口仍需登录和权限。

### 外部连接检查先通过测试运行（2026-10-28 调整）

当前默认不注册中物云/MQTT 的 HTTP 诊断 Controller 或 RPC 实现，`guard.diagnostics.http-enabled=false`。本机凭证文件不会自动开启这些 HTTP 入口，ping 始终不访问供应商。

模拟单元测试不联网；实际连接检查使用下面的显式测试命令，不需要先启动 Web 服务或登录：

```powershell
mvn -pl guard/guard-server -am test "-Dtest=GuardConnectivityLiveTest" "-Dguard.live-test=true" "-Dsurefire.failIfNoSpecifiedTests=false"
```

此项属于实际网络连通性测试，会读取本机凭证，执行 按配置协议发送 HEAD 和 MQTT 登录后退出；不订阅、不发布、不发检测指令。网络失败时测试如实失败，不将其混入默认离线单测。

### 预留的需登录 HTTP 诊断（默认关闭）

以下管理端/RPC 路径及本地 API 实现仅在显式设置 `guard.diagnostics.http-enabled=true` 时注册；目前仅针对该预留模式执行模拟 Web/RPC 回归。普通运行请使用 ping 与测试代码。

管理端：

```http
POST /admin-api/guard/integration/connectivity/check
Authorization: Bearer <管理员登录令牌>
```

内部 API：

```text
POST /rpc-api/guard/integration/connectivity/check
```

无请求 Body，不接受用户指定目标 URL、设备编号或 Topic，避免通过诊断接口任意访问其他目标。

管理端与内部 API 均要求登录，Service 层同时检查 ADMIN 用户类型与 `guard:integration:check` 权限。因此不能用普通用户 Token 或仅修改 URL 绕过管理权限。启用后的本地 API 调用也经过相同方法级校验。Guard 的 HTTP 入口会在安全过滤器之前清理 login-user，防止直接伪造内部身份头。其他模块远程调用时必须显式传入管理员 Bearer Token：`api.checkConnectivity("Bearer " + accessToken)`；仅依赖上游默认的 login-user 透传不能通过此入口。单体本地调用使用已有安全上下文，可传 null。纯服务身份的授权机制尚未实现，不能匿名访问。

权限需要在现有权限管理中分配；本次没有擅自修改菜单和角色数据库。诊断会建立外部连接，应按需调用，并在接入网关时设置合理限流。

响应示意（示例不是承诺当前 HTTP 可达）：

```json
{
  "code": 0,
  "data": {
    "checkedAt": "2026-10-27T00:00:00Z",
    "http": {
      "state": "REACHABLE",
      "remoteCode": 200,
      "detail": "已收到 HTTP 响应；不代表业务接口或签名鉴权成功"
    },
    "mqtt": {
      "state": "AUTHENTICATED",
      "remoteCode": null,
      "detail": "MQTT 连接及账号认证成功；未订阅或发布，Topic 权限尚未验证"
    },
    "httpAuthentication": "UNVERIFIED"
  }
}
```

外层 code=0 仅表示诊断完成；必须检查 http/mqtt 各自的 state，不能将其视为所有连接成功。时间字段的具体序列化形态跟随所在应用的 Jackson 配置。

状态：DISABLED（未启用）、NOT_CONFIGURED（信息缺失）、REACHABLE（收到 HTTP 响应）、AUTHENTICATED（MQTT 登录成功）、FAILED（失败）。HTTP 401/403/404 等响应也能证明网络可达，但不能证明业务鉴权成功。

本次APISIX公开路由仅覆盖`/v2-pass/guard/...`，直接转发192.168.11.40:48080并保留路径。管理接口仍为`/admin-api/guard/...`，不通过该公开路由开放。

## 3. 凭证和本地配置

用户提供的测试账号已经写入工程根目录 `.guard-local.properties`。该文件已加入 Git 忽略，并限制为当前 Windows 账号及 SYSTEM 可访问。实际密钥不放入源码、示例、API DTO、README、断言或日志。

配置加载位置：

1. classpath 的 guard-defaults.properties 提供默认值，诊断和 MQTT 默认关闭。
2. 默认读取进程工作目录下 `.guard-local.properties`。
3. 可通过 `--guard.local-config=<外部配置文件的绝对路径>` 指定文件。
4. Spring 外部配置、标准环境变量和命令行可覆盖这些低优先级 PropertySource。默认文件中也支持 ZHONGWUYUN_APP_KEY / APP_SECRET / MQTT_USERNAME / MQTT_PASSWORD 环境变量占位符；存在本地同名配置时先核对实际优先级。

从示例创建自己的配置时，在本机填写真实值；不要提交或分享填好凭证的文件。更换工作目录时需要明确指定外部文件路径。生产使用独立凭证及受控外部配置，不复用开发者本地文件。

可配置项：

```properties
guard.zhongwuyun.connectivity-enabled=false
guard.zhongwuyun.http.base-url=http://healthtest.woosleep.cn/
guard.zhongwuyun.http.allow-insecure-http=true
guard.zhongwuyun.http.timeout-seconds=5
guard.zhongwuyun.http.app-key=<外部注入>
guard.zhongwuyun.http.app-secret=<外部注入>
guard.zhongwuyun.mqtt.enabled=false
guard.zhongwuyun.mqtt.broker-uri=tcp://120.26.22.159:1883
guard.zhongwuyun.mqtt.timeout-seconds=5
guard.zhongwuyun.mqtt.username=<外部注入>
guard.zhongwuyun.mqtt.password=<外部注入>
```

MQTT 使用用户本次明确提供的 TCP 1883，未沿用文档含义未确认的 8083。此连接配置仅针对测试环境；生产传输与访问规则另行确认。

## 4. 单体与独立启动

### 单体

重新导入 Maven 后运行现有 YudaoServerApplication。工作目录设为工程根目录，或显式指定 guard.local-config。Guard 不开启 Nacos，不创建外部 MQTT 连接；只有有权限的调用者执行诊断时才进行外部检查。

### 独立服务

IDEA 运行 `cn.iocoder.yudao.guard.GuardServerApplication`，默认端口 48090，主方法默认加载 guard.yaml 和 guard-local.yaml。IDEA 命令过长时使用 @argFiles。若绕过 main 方法自行创建 SpringApplication，需要显式指定 `spring.config.name=guard`。

独立模式需要通过 system 服务校验真实 Token 和权限，通过 infra 提供对应日志能力；本地配置默认地址为 48081、48082，可通过 GUARD_SYSTEM_URL、GUARD_INFRA_URL 覆盖。服务可以先启动，但未接通这些服务不能声称真实登录已联调。

独立 RPC 为认证、权限和两类日志客户端设置不同 contextId，避免同服务多客户端的配置冲突。local.yaml 的 URL 配置也按各 contextId 登记，不能只按 system-server / infra-server 配置后假定它们会自动匹配。它只替换独立入口下的两项 RPC 自动配置，不修改公共框架，也不开启全局 Bean 覆盖。

打包（从工程根目录）：

```powershell
mvn -pl guard/guard-server -am package "-Dtest=*Guard*Test,Zhongwuyun*Test" "-Dsurefire.failIfNoSpecifiedTests=false"
```

产物：

- guard-server.jar：普通主产物，供 yudao-server 聚合。
- guard-server-exec.jar：带 exec classifier 的独立可执行包。

```powershell
java -jar guard/guard-server/target/guard-server-exec.jar
```

注意：这是本模块的双产物策略，不代表已经替其他旧模块修复了单体打包问题。

### 后续 Nacos 微服务模式

```powershell
mvn -pl guard/guard-server -am package -Pguard-cloud "-Dtest=*Guard*Test,Zhongwuyun*Test" "-Dsurefire.failIfNoSpecifiedTests=false"
java -jar guard/guard-server/target/guard-server-exec.jar --spring.profiles.active=cloud
```

准备 NACOS_SERVER_ADDR、NACOS_USERNAME/PASSWORD、NACOS_NAMESPACE/GROUP 和正确的 guard-server-cloud.yaml。cloud profile 不加载本地固定 system/infra URL，默认使用服务发现。guard-cloud 是本次新增的构建 Profile，不是上游已有通用开关。

网关已新增 `/admin-api/guard/** → grayLb://guard-server`。不对公网开放 /rpc-api；APISIX 也只开放必要路径。

拆分时，从 yudao-server 移除 guard-server 实现依赖，保留调用方的 guard-api，并显式登记 GuardIntegrationApi Feign 客户端。全单体的 Feign 排除与混合部署需要单独装配，不能简单删掉依赖就认为完成切换。后续上线还需验证 Nacos 3.0.3 连接、真实服务间身份、网关路由和权限传播。

## 5. 测试与当前结果

常规测试不读取真实根目录凭证，不连 MQTT、不请求供应商、不访问数据库。覆盖：

- HTTP 收到 401 时仅标记可达、HEAD 不携带凭证、传输失败不泄露原始异常。
- MQTT 禁用不创建连接、clean session、短随机 clientId、不自动重连、成功与失败都释放客户端，不订阅、不发布。
- 总开关关闭时无网络调用，DTO 可以 JSON 往返且不包含凭证。
- 管理员缺少权限、本地 API、内部 RPC、普通用户同编号越权及伪造 login-user 头的拒绝场景。
- 实际 Spring Boot Web 启动、管理/RPC 路径、匿名拒绝、模拟有效管理员授权后的实际 HTTP 调用。
- 不替换 Feign 客户端的真实 HTTP 回归：本机 system 协议桩验证 Token/权限调用及 local.yaml 中按 contextId 设置的 URL。

单体 yudao-server 及其 29 个 reactor 项目编译通过；独立 exec JAR 已实际启动并验证匿名访问管理端/RPC 均返回未登录结果，临时验证进程已停止。完整单体运行、真实 system/infra 登录联调和 Nacos 云环境尚未验收。

显式真实连通性检查（从工程根目录）：

```powershell
mvn -pl guard/guard-server -am test "-Dtest=GuardConnectivityLiveTest" "-Dguard.live-test=true" "-Dsurefire.failIfNoSpecifiedTests=false"
```

该测试默认跳过，只有显式开启才读取本机配置并建立连接。其失败意味着对应连通条件未满足，不应在 CI 中未经授权默认运行。

2026-10-27 实测：

| 项目 | 结果 | 边界 |
| --- | --- | --- |
| 常规测试与模块打包 | 14 项通过，真实检查 1 项默认跳过 | 不等于整个旧工程或全微服务环境验收 |
| MQTT TCP 1883 | 已成功连接并认证 | 未订阅/发布，未验证设备 Topic ACL |
| HTTP 测试域名 | DNS 可解析，80 端口 TCP 可连接 | 仅证明这些层面，不代表 HTTP 业务接口成功 |
| HTTPS 443 | 当前机器连接超时 | 真实环境专项测试因此失败；需供应商确认 HTTPS 入口或排查网络 |
| HTTP 业务签名 | UNVERIFIED | 未发送猜测签名，AK/SK 有效性尚未验证 |

## 6. 三方 API 已知疑点及下一步

文档明确写有 HserialNo_SHA256，并且排序/拼接示例损坏。本次只提供 ZhongwuyunRequestSigner 扩展点，没有把疑似 HMAC-SHA256 当成已确认协议实现，也没有使用真实 AK/SK 发猜测性请求。

后续接入顺序：

1. 供应商确认 HTTPS 测试入口，提供完整签名规则、可运行样例和测试向量。
2. 实现签名与 HTTP 客户端，先验证只读报告查询，再接开始/停止检测；为有副作用请求明确幂等与超时后的结果确认，不盲目自动重试。
3. 确认 serialNo 与 MQTT deviceId 映射、Topic ACL、QoS、保留消息和重连要求。
4. 增加报告与事件 Inbox、唯一约束、持久化任务和幂等处理；MySQL 5.7 使用 utf8mb4_unicode_ci，并核对驱动，不能使用 SKIP LOCKED。
5. 回调签名、重放校验与应答规范确认后，再开放最小回调入口；当前不提供匿名回调占位接口，也不返回虚假的“接收成功”。
6. 先完成可信的业务接入，再按需要暴露 MCP；不把供应商健康评估字段直接当作已验证医学诊断。

本次没有调用 start/stop/upload，没有生成报告，没有后台订阅器或自动重试任务，也没有修改现有数据库或提交推送代码。

## 2026-10-28 验证补充

新增免登录 GET ping 与其他方法仍需认证的回归通过；诊断 HTTP/RPC 默认不注册、显式开关启用的验证通过；预留远程模式的 HTTP/Feign 回归通过。

在 IDEA 中检查真实连接：运行 GuardConnectivityLiveTest，并设置 VM options（路径按实际位置）：

```text
-Dguard.live-test=true
-Dguard.local-config=D:/ow/yudao/yudao-cloud/zuolian-cloud/.guard-local.properties
```

普通模拟测试无需这些参数。真实连接测试默认跳过；此前的 HTTPS 超时与 MQTT 登录成功是 2026-10-27 的结果，本次修改没有重新请求供应商。

## 2026-10-28 连接检查拆分与错误定位

根据实际运行日志，GuardConnectivityLiveTest 已拆成 checkHttpReachability 和 checkMqttAuthentication，独立显示 HTTPS/MQTT 结果。仍需相同的 guard.live-test 与 guard.local-config VM 参数。

HTTPS 探测现在按异常类型区分 DNS、TLS、建立连接超时与请求等待超时，始终不输出原始异常中的潜在敏感内容。JDK 21 下 7 个相关模拟场景通过；显式真实检查为 MQTT 成功、HTTPS 建立连接超时，整体仍返回失败。

当前机器复查测试域名 80 端口可连接、443 端口超时，需确认供应商 HTTPS 入口或网络策略；尚未验证 AK/SK。只测试 MQTT 时在 IDEA 运行 checkMqttAuthentication，或 Maven 指定 `-Dtest=GuardConnectivityLiveTest#checkMqttAuthentication`。

## 2026-10-28 按用户确认切换测试地址为 HTTP

本机配置改为 http://healthtest.woosleep.cn/，同时显式启用 guard.zhongwuyun.http.allow-insecure-http=true。源码默认仍要求 HTTPS，只有已确认的 HTTP 测试环境打开此开关。

JDK 21 下 8 个 HTTP 模拟用例通过；单独运行 GuardConnectivityLiveTest#checkHttpReachability 实测通过：state=REACHABLE，remoteCode=404。这是对根路径 / 的 HEAD 响应，说明 HTTP 服务可达，不代表具体业务 API、签名或 AK/SK 已验证。当前 HTTP business authentication 仍为 UNVERIFIED，本次没有携带密钥或发送设备指令，也未重复检查 MQTT。

## 2026-10-28 启动监测与实时推送试验

新增 GuardMonitoringLiveTest（默认跳过），流程为：校验明确设备列表 → MQTT 精确订阅并检查 SUBACK → HTTP start → 检查 code/flag/status/reportId → 等待匹配本次报告的首条 VITAL_DATA → 关闭临时 MQTT 会话。保留供应商 bodyMontion 等原始字段，不做临床判断。

该测试会真实启动指定设备，只有明确需要时才运行；不同 reportId 的 start 可能终止设备原来的快检。不自动重试，不自动发送 stop。HTTP 超时或结果不完整时不能直接假定设备未启动，应先确认设备状态。

VM options：

```text
-Dguard.monitoring-live-test=true
-Dguard.local-config=D:/ow/yudao/yudao-cloud/zuolian-cloud/.guard-local.properties
```

设备和 reportId 不写死在源码；设备列表从私有配置的 guard.monitoring.serial-nos 与 guard.monitoring.device-ids 读取，并按顺序映射。guard.monitoring.wait-seconds 控制接收等待时间（5–60 秒）。只测试某个已配置设备可增加 guard.monitoring.only-device VM 参数，不能用它选择配置外的设备。reportId 每次生成，长度小于 32。

签名仍未获供应商确认。TrialZhongwuyunSigner 仅在 src/test 中实现一次明确的协议假设：HMAC-SHA256 + Base64，ak/nonce/timestamp 固定前缀，平面业务参数 ASCII 排序。必须在私有配置显式设置 guard.monitoring.signing-hypothesis=HMAC_SHA256_FIXED_PREFIX。不枚举算法，不把该试验类注册成业务 Bean，也不打入生产 JAR。

新增 ZhongwuyunMonitoringProtocolTest 的 5 项测试已通过，涵盖精确 Topic、设备/报告关联、DEVICE_STATE 与 VITAL_DATA 区分、业务失败判断及独立 HMAC 测试向量。通过这些用例不代表供应商已认可签名规则。

实际执行：Broker 接受了两台指定设备的精确 Topic 订阅；两台 start 均返回 HTTP 200、code=201、flag=false。第二台明确返回“设备号不正确”；第一台最初未记录 message，不推断其错误说明完全相同。没有确认启动成功，没有获得本次报告的 VITAL_DATA。订阅获接受不证明设备存在或编号映射正确。

下一步需要供应商确认：用户给出的出厂 SN 对应的接口 serialNo/MAC、MQTT deviceId、测试 AppKey 的设备绑定关系，以及完整签名规则。本次不重试启动或扩大订阅范围。

## 2026-10-28 用户授权重试：启动与首条体征接收通过

随后按用户“再试试看”对两台指定设备各单独执行一次 GuardMonitoringLiveTest，两项均通过（Failures=0，Errors=0）。均先订阅精确 Topic，再发送一次 start；返回 HTTP 200、code=200、flag=true、status=1，随后收到匹配对应设备和本次新 reportId 的 VITAL_DATA，invalidPackets=0。临时 MQTT 连接已释放，没有主动发送 stop。

当前链路结论更新为：这两台设备的启动监测与首条实时体征接收已跑通。前节 code=201 的失败记录属于此前尝试，其原因尚未查明。本次没有修改编号映射或试验签名算法，也没有扩大订阅范围。

只验证到首条推送；监测完成通知、最终报告、长期稳定性及正式签名协议仍待验证。详细设备与测量记录同步至 Obsidian「中物云/三方API/单元测试类说明文档.md」，不在此保存真实健康数据。

## 2026-10-28 完成流程准备与报告查询权限问题

GuardMonitoringLiveTest 新增可选 guard.monitoring.await-completion=true，接收本次设备/报告的 COMPLETE_NOTICE 和 REPORT_DATA 后才认为 MQTT 完成流程通过；等待时长使用 guard.monitoring.completion-wait-seconds（默认300，5–1800秒）。不会自动 stop，MQTT 通知也不代表 HTTP 回调已验证。该完整模式尚未对新任务实测。

新增 guard.monitoring.observe-existing=true，只观察已有任务，不发 start/stop。按设备提供 guard.monitoring.report-id.<deviceId>，可搭配 only-device。本次对上一轮两台被动监听约30秒，未收到新体征、设备状态或完成通知，真实监听断言未通过；不能据此推断离线或任务未结束。此前订阅结束后错过的通知可能无法重放。

新增 GuardReportLiveTest（guard.report-live-test=true，默认跳过），使用明确既有 reportId 调用 /openapi/v3/monitor/simple-result。两份既有报告均 HTTP200、业务code403、flag=false；按供应商文档为权限不足，需确认报告接口权限，不能冒充“报告未生成”。不切换签名猜测、不启动设备、不输出完整健康报告。

完成通知关联的6项模拟测试通过。HTTP回调尚未实现或开放：先确认供应商可达的接收地址、登记 notice/result 完整URL及鉴权/重试/应答规则。正常快检自动结束；stop 是独立的主动中断场景，未在本轮调用。详细流程与现场配合事项见 Obsidian 单元测试类说明文档第12节。

## 2026-10-28 指定设备完整 MQTT 流程通过

按用户指定，对一台设备仅启动一次，先收到体征，过程中收到两条ERROR_NOTICE，随后收到严格匹配本次设备/报告的COMPLETE_NOTICE和REPORT_DATA（均非retained消息）。完整测试通过，总耗时约269.8秒，未发stop；不能将该耗时当作供应商标准时长。本次旧日志没有具体错误码，不猜测异常原因；后续版本已补数值errCode日志。

完成前后查询simple-result均业务403，报告页get-report-url则code200、flag=true并返回reportUrl/key。因此指标API权限和页面URL权限需分别确认，不能统称所有报告均无法获取。HTTP回调尚未验证；浏览器打开超时，取得URL未能证明页面可显示。详细设备、报告号、页面链接及结果已同步Obsidian测试说明第13节。

GuardReportLiveTest 新增 guard.report.query-path 白名单（默认simple-result，另允许get-report-url）。可通过 guard.report.url-output 显式本地导出reportUrl；不输出单独key，不记录整份健康报告。

本轮没有调用文档2.4的monitor/upload：它是需要原始heart_data数组的独立入口，数组签名/采集要求尚待确认，不能与设备MQTT推送混为一谈。

## 测试环境报告链接协议约定（2026-10-28）

按用户确认，healthtest.woosleep.cn 的报告页面使用 HTTP。后续 GuardReportLiveTest 导出报告链接时，统一通过 MonitoringProtocol.normalizeReportUrl，将该精确域名返回的 https:// 自动调整为 http://；已是 HTTP 的链接保持原样。原始路径、reportId 及其他查询参数的编码保持不变，其他域名和生产环境协议不调整。

测试 API 基地址此前已配置为 http://healthtest.woosleep.cn/，允许 HTTP 的显式开关继续保留。当前已存在的报告链接本身为 HTTP，无需再次启动检测或查询报告。本约定位于现有测试工具；未来实现正式报告查询或回调接收时，需在测试环境的报告URL处理边界复用同一规则，不应全局替换任意链接协议。


## 用户参数补传准备（2026-10-28）

新增 GuardSupplementLiveTest.supplementConfirmedUserInfoOnce，使用测试环境 POST /openapi/v3/monitor/supplement-user-info。仅发送 serialNo、reportId、age、height（cm）、weight（kg）、gender（1女2男）、bmi；BMI由已确认的公斤体重和米身高计算并保留两位小数。

后台网页 /api/quick/main/saveQuickMsg 与 OpenAPI 是不同入口，不能复用网页登录 Bearer/Cookie，也不能未经确认照搬 sex 编码或 kg 字段的单位。姓名、手机号、memberId、生日不在补传白名单中，不发送、不存入源码。当前等待用户确认性别与体重单位，尚未执行真实补传。

测试必须显式设置 guard.supplement-live-test=true、guard.monitoring.only-device 和对应 guard.monitoring.report-id.<deviceId>。本机私有配置需设置 guard.monitoring.user-info-confirmed=true，以及 guard.monitoring.user.age、guard.monitoring.user.gender、guard.monitoring.user.height-cm、guard.monitoring.user.weight-kg。确认标记默认为缺失，未配置则在发请求前拒绝执行。

该测试严格限定 healthtest.woosleep.cn 的已确认HTTP测试入口，只发送一次，不自动重试，不重新start，不发stop。HTTP/业务状态、报告号与生成状态均通过检查后，才认为补传已受理；补传成功不等于详版已生成，也不代表HTTP回调已验证。超时后应先确认供应商状态，不能直接再次补传。

GuardReportLiveTest 的查询白名单增加 /openapi/v3/monitor/ext-detail-result，可通过 guard.report.query-path 指定。详版接口尚未实测，不能从简版403推断其权限结果。

## 2026-10-28 用户确认后补传与详版查询均被拒绝

用户确认性别及公斤体重后，对指定既有报告仅调用一次supplement-user-info，返回HTTP200、业务code403、flag=false；随后只读查询ext-detail-result，同样code403、flag=false，无报告数据。两项真实测试未通过，没有重新start、stop或重试补传。

按文档403为权限不足，需供应商核查测试AppKey的v3补传及详版查询权限/入口。此前报告URL查询成功不能证明这些接口有权限。未复用生产网页Bearer/Cookie；个人信息仅在Git忽略的私有配置中，源码及本说明不保存真实用户参数。详细联调记录已同步Obsidian测试说明。


## DEVICE_STATE 独立观察测试（2026-10-28）

新增 GuardDeviceStateLiveTest.observeBedAndAwayStatesWithoutStartingMeasurement。与监测体征测试分开，不依赖本次报告号或先收到VITAL_DATA，避免漏掉无检测报告时的设备状态。

```text
-Dguard.device-state-live-test=true
-Dguard.monitoring.only-device=Z4U525050178
-Dguard.device-state.wait-seconds=180
-Dguard.local-config=D:/ow/yudao/yudao-cloud/zuolian-cloud/.guard-local.properties
```

默认跳过；等待时长允许5–1800秒。只选择私有配置中的明确设备，使用随机clientId和临时cleanSession，订阅精确Topic，不请求HTTP、不调用start/stop、不发布MQTT消息，结束释放连接。broker订阅QoS申请为1，实际投递质量由Broker与发布方共同决定。

按精确Topic、deviceId及msgType=DEVICE_STATE过滤；payload.state必须为整数。输出state、previousState、isInitial、timestamp、retained以及是否存在reportId，不输出原始健康报告或凭证。state=3为离床、state=4为在床；其他状态单独记录。

测试须在本轮收到非retained的state3及state4才能通过；历史retained状态单列，不计作本轮两种实时消息。即使两种消息都收到，也仍需现场动作核对其真实性及延迟，不能仅凭消息将设备准确性视为已验证。只收到一种或无状态消息时未通过，但不据此断言设备离线、有人或无人。

### DEVICE_STATE 本轮实测结论（2026-10-28）

对指定设备执行两轮各180秒的独立MQTT观察：每轮收到一条非retained的DEVICE_STATE，均为state3、previousState4、isInitial=false，无reportId。连接均正常、invalid=0，并持续收到其他类型消息；没有start/stop/publish。

因此状态通道和离床消息接收已验证；在床state4未直接收到，两轮双状态断言均未通过。用户第二轮反馈正在床上保持，其后仍收到state3，需进一步对齐现场动作时间、设备床位映射和供应商识别/推送逻辑，不能判为准确性通过。previousState4不等于已收到在床通知。详细设备、事件时间及证据同步至Obsidian测试说明。两轮临时会话已关闭，未继续无限监听。


## 独立设备白名单的 MQTT 被动观察（2026-10-28）

新增 GuardMqttObservationLiveTest.observeExplicitDevicesWithoutCommands，使用私有配置 guard.observation.device-ids（一至两台明确deviceId）独立订阅，避免将新的MQTT编号未经确认写入HTTP serialNo映射或改变此前测试设备配置。

```text
-Dguard.mqtt-observation-live-test=true
-Dguard.observation.wait-seconds=180
-Dguard.local-config=D:/ow/yudao/yudao-cloud/zuolian-cloud/.guard-local.properties
```

默认跳过，观察时间允许5–1800秒。逐一订阅 v1/monitor/devices/{deviceId}/stream，不使用通配符，不发送HTTP、start/stop或MQTT指令。要求消息Topic与deviceId匹配，不要求reportId；分别统计VITAL_DATA、DEVICE_STATE、COMPLETE_NOTICE、REPORT_DATA、ERROR_NOTICE及其他消息。控制台只输出有限的体征采样、状态码及错误码，不输出完整原始报告或凭证。

retained消息单独标记，不算本轮新的非retained消息。测试通过条件为所有指定设备均收到匹配的非retained消息且观察期间未断连，不等于物理采集准确性或双向在离床识别已验证。没有消息不等于设备离线或编号错误，需另核对发布条件、编号映射和权限。结束关闭临时会话。

### 新编号设备观察与隔离配置（2026-10-28）

对两台新编号设备被动观察180秒，其中一台未收到消息，另一台在用户授权的单次start后开始收到体征。无解析错误或断连，未收到DEVICE_STATE；双设备观察未全部通过。不能把启动后数据归类为无检测任务时持续推流，也不能据无消息断言另一台离线。

为指定单设备完整监测创建Git忽略的.guard-device275.properties，ACL沿用原私有配置；保留原本地映射，移除先前检测者资料，不复用生产网页登录Token。本次设备编号与报告结果详见Obsidian测试说明。没有进度字段时，观察日志的-1仅是缺失占位。


### 新指定设备完整流程结果（2026-10-28）

单次start成功且收到体征，但300秒内未收到本次COMPLETE_NOTICE/REPORT_DATA；测试未通过，没有发stop，不能据此断言设备已停止。简版/详版查询均业务403；报告URL查询code200、flag=true却返回空reportUrl，未取得可用报告页。没有沿用上一位检测者信息、没有补传或调用upload。

修复报告测试误判：URL接口仅data非空不足以判为ready，必须有HTTP(S)绝对URL且不含userinfo，空值/相对路径等判为未就绪，不导出或展示伪造链接。协议回归7项通过，外部报告查询因空链接保持失败。需供应商确认设备检测时长及有效数据条件、完成通知和报告查询权限。详细编号/报告号/响应结果同步Obsidian测试说明。

### 612219200275 在床/离床补充观察与回调前置条件（2026-10-28）

用户表示先离床，并在首轮明确反馈仍在离床。针对275独立观察300秒：DEVICE_STATE为空，收到133条其他消息；再观察120秒：没有任何消息。两轮连接正常、invalid=0，状态双向测试均未通过，临时MQTT会话已关闭。未收到用户明确确认“本轮已上床”，不将操作建议当作现场已完成的动作记录，也不凭无消息判断设备离线。

用户转述供应商技术人员说明：收到回调后可以查询简版/详版。文档3.3要求接入方实现报告通知（原文模板/api/v1/report/notice，本项目实际/v2-pass/guard/report/notice），收到serialNo、reportId、type=1后主动查询报告。此前尚未部署/登记该HTTP回调，因此已有403虽按错误码表标注“权限不足”，其根因仍未确认，不能排除供应商查询前置条件/流程限制；需完成HTTP回调后复查，再由供应商解释403，不能断言一定是AppKey未开权限。

MQTT REPORT_DATA不等于HTTP notice回调；报告页URL接口成功也不能替代HTTP回调验证。详版还须先提供有效用户资料，或补传成功后等待详版生成，不保证一次notice后任何报告都能查询。

建议Guard接收独立供应商回调路由，校验约定鉴权和参数后幂等持久化，返回供应商要求的code="200"、flag=true、message，再异步查询报告；不要直接使用芋道默认业务code=0代替供应商应答。简单MySQL回调事件/任务表即可先实现，不必引入Kafka。正式开放前需确认完整可达HTTPS回调URL、鉴权签名、重试/超时、简详版就绪标识。当前并未实现或对公网开放该回调。


## 2026-10-28 HTTP报告回调已实现

两个POST入口为/v2-pass/guard/report/notice和/v2-pass/guard/report/result，默认关闭。独立共享令牌鉴权，参数校验，先提交MySQL收件箱再返回供应商code="200"；跨实例归并重复投递，存储失败应答503。接收不依赖用户登录/tenant-id，精确租户忽略路径和微服务网关路由已加入。根私有配置中已生成入口令牌，未自动启用。

部署前导入sql/mysql/guard_callback_inbox.sql、配置enabled/token、重启，再登记供应商可达的完整URL。详见[回调配置说明](CALLBACKS.md)和config/guard-callback.properties.example；Obsidian已同步同名说明。notice仅落为PENDING_QUERY，未自动查询指标，正式出站签名仍待确认。

新增6项实际HTTP/H2/JDBC测试通过；Guard模块总计35通过、7显式外部测试跳过。普通及exec JAR构建、单体/网关编译通过；尚未验证公网供应商真实回调或真实RDS5.7数据库。


### guard改名后的最终验证（2026-10-28）

清理旧编译产物后重建，Guard模块42项中35通过、7真实外部测试默认跳过。新版/v2-pass/guard/test/ping及两个回调路径已在实际本机HTTP测试中验证，管理和RPC权限测试继续通过。

单体yudao-server、网关和guard普通/exec产物打包全部通过。独立exec包包含cn.iocoder.yudao.guard.GuardServerApplication及GuardReportCallbackController，无旧guardian类；单体包依赖guard-server，无旧guardian依赖。APISIX配置解析确认目标为192.168.11.40:48080且无URI重写。新私有配置与旧文件的凭证值逐项相等，未发现凭证进入非忽略源码。

以上为本机测试/构建及配置检查，未下发APISIX、部署192.168.11.40或修改真实数据库。需要重新加载IDEA Maven项目、部署新版及配置guard.*后生效；若已创建旧回调表，按回调说明执行一次性更名迁移。
