# 中物云回调接口说明（按供应商文档，无令牌）

更新日期：2026-10-29。

按用户要求，已取消本项目额外添加的回调令牌校验。供应商只需POST application/json；不需要callbackToken参数、X-Guard-Callback-Token请求头、用户登录Token或tenant-id。此前2026-10-28版本中关于独立回调令牌的要求已经废止。

## 接口地址

```text
POST https://example.invalid/v2-pass/guard/report/notice
POST https://example.invalid/v2-pass/guard/report/result
Content-Type: application/json
```

当前公网域名example.invalid已实测可接收POST回调。APISIX保持完整路径转发到应用，不增加/admin-api或/app-api，不使用HTTP重定向，不附加用户登录认证。文档原文/api/v1/report/...为模板，供应商登记时使用实际完整业务地址。

## 报告生成通知 notice

```json
{
  "serialNo": "612219200275",
  "reportId": "RPT202610290001",
  "type": 1
}
```

serialNo、reportId使用真实检测任务对应值；reportId长度1至31字符，type固定1。示例仅说明结构，不代表该报告已生成。

## 报告页面结果 result

```json
{
  "serialNo": "612219200275",
  "reportId": "RPT202610290001",
  "reportType": "SLEEP",
  "reportUrl": "http://healthtest.woosleep.cn/web/quickCheckReport?reportId=RPT202610290001",
  "timestamp": 1793232000000,
  "status": "COMPLETED"
}
```

实际使用当前毫秒时间戳和真实报告链接。status为COMPLETED或FAILED；COMPLETED要求HTTP(S)绝对URL，FAILED允许空URL。测试域名healthtest.woosleep.cn的HTTPS报告链接转成HTTP，其他域名不改变协议。不在回调线程访问传入的URL。

## 应答与持久化

成功应答：

```json
{"code":"200","flag":true,"message":"回调接收成功"}
```

- 只有数据库提交成功后才返回成功；不是芋道CommonResult的code=0。
- notice进入guard_callback_inbox，状态PENDING_QUERY；result为RECEIVED。
- 重复投递归并并累计delivery_count；并发投递由MySQL唯一键约束。
- 参数错误HTTP400，正文超过32KiB为413，存储失败为503且flag=false。
- 外部Authorization、login-user及tenant-id不作为用户身份或业务归属依据。后台管理和RPC仍执行原有鉴权，只放行这两个回调方法。

## 配置

先创建guard/sql/mysql/guard_callback_inbox.sql中的模块自有表，再启用：

```properties
guard.zhongwuyun.callback.enabled=true
```

单体local从仓库根目录.guard-local.properties读取该配置；yudao-server/application-local.yaml使用spring.config.import提前加载。独立部署可配置callback.jdbc-url/jdbc-username/jdbc-password，单体默认复用MySQL DataSource。

已移除callback.token和callback.allow-query-token属性、默认值、配置示例及本机旧令牌项；不再要求配置令牌。其他环境默认仍关闭回调，需要明确开启。

## 回调后查询简版报告

供应商生成报告并发送notice后，接入方使用该notice里的serialNo和reportId，主动POST /openapi/v3/monitor/simple-result。该开放API的AK/SK及X-AK、X-Timestamp、X-Nonce、X-Signature签名要求保持不变；取消的是我方接收回调的额外令牌，不是供应商开放API签名。

```json
{"serialNo":"612219200275","reportId":"RPT202610290001"}
```

测试环境使用现有http://healthtest.woosleep.cn。成功应验证供应商code="200"、flag=true以及非空data。205表示报告未就绪，可有限重试。result中的reportUrl是H5页面地址，不是JSON指标接口。

目前回调负责落库与应答，没有自动报告查询worker。GuardReportLiveTest用于主动查询已知报告；试验签名仍仅在test代码中。2026-10-28对已知旧报告实查返回业务403，未获取data，原因待供应商核实。取消我方回调令牌不会自动解决供应商查询403；本轮不启动检测、不修改报告。

## 测试

- GuardReportCallbackTest：6项隔离集成测试，包含无令牌接收、身份隔离、JSON/URL/大小校验、重复与并发落库、存储失败返回503。
- GuardCallbackHttpLiveTest：4项真实已启动单体测试，无任何令牌文件依赖；验证notice无令牌接收与重投、result无令牌接收、无效参数返回400、后台用户接口仍要求登录。

离线测试：

```powershell
mvn -pl guard/guard-server -am test "-Dtest=GuardReportCallbackTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```

真实HTTP测试（先启动更新后的单体）：

```powershell
mvn -pl guard/guard-server -am test "-Dtest=GuardCallbackHttpLiveTest" "-Dguard.callback-live-test=true" "-Dguard.callback.base-url=http://127.0.0.1:48080" "-Dsurefire.failIfNoSpecifiedTests=false"
```

真实测试会保留serial_no=CALLBACK-HTTP-TEST、report_id以CBTEST-开头的合成记录，不操作设备，不生成真实报告。

## 交付边界

本机验证与公网验收分开记录。此前验证进程仅监听127.0.0.1:48080；向供应商交付前须确认应用内网监听地址、APISIX透传、公网HTTPS域名与证书，再由供应商发送真实notice/result。不能把localhost或内网地址当作已验收的公网地址。

依据：本地《三方API.md》3.2报告推送、3.3报告生成通知与2.6简版指标结果获取，以及本次用户明确要求取消额外回调令牌。


## 2026-10-29 实测结果

取消令牌后的GuardReportCallbackTest 6项通过，GuardCallbackHttpLiveTest 4项真实HTTP测试通过，合计10项通过。单体包构建成功。有效notice/result请求仅携带Content-Type和JSON，无用户登录、无回调令牌时返回供应商code="200"、flag=true；缺少必要字段返回HTTP400，后台用户资料接口仍返回业务401。本轮本机验证进程完成后关闭，IDEA重新启动yudao-server即可使用新版本；没有部署公网网关或重复查询供应商报告。


## 2026-10-29 公网回调实测通过

实际公网地址：https://example.invalid/v2-pass/guard/report/notice 和 https://example.invalid/v2-pass/guard/report/result。使用application/json，不带用户登录、回调令牌或tenant-id，notice与result均返回HTTP200、code="200"、flag=true。重复notice仍成功；实际MySQL查询确认NOTICE=PENDING_QUERY、delivery_count=2，RESULT=RECEIVED。使用独立CBPUB-测试报告号和CALLBACK-HTTP-TEST序列号，不操作真实设备。

GET返回芋道“账号未登录”，原因是未注册GET回调方法，请求落入默认安全链；供应商应使用POST。POST不带Content-Type时返回“请求类型不正确:Content-Type is not supported”；POST application/json但正文为空对象时返回HTTP400、flag=false、回调参数错误。发送完整JSON后接收与落库均正常，不需要增加GET回调或放开全局安全配置。

本次已确认公网路由、POST JSON透传及本地数据库落库链路，替代此前“公网未验证”的状态；尚未收到供应商本人的真实报告回调，也不表示简版报告业务403已解决。
