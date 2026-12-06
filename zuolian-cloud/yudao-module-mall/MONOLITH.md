# 商城单体开启记录

更新：2026-10-29

## 接入范围

`yudao-server` 聚合 member、pay、product、promotion、trade、statistics，同时保留 system、infra、guard、iot。继续使用 `YudaoServerApplication`，不单独启动商城微服务，不额外引入 Kafka。

新增 pay、product、promotion、trade、statistics 五个 server 依赖；对应模块 Boot 插件增加 `classifier=exec`：普通 JAR 供聚合，exec JAR 供后续独立部署。已检查最终 yudao-server.jar 中六个业务依赖（含会员）的类均在正常 JAR 路径，而非 BOOT-INF/classes 嵌套路径。

## 本地配置

`yudao-server/src/main/resources/application-local.yaml` 的支付渠道回调基地址为 `${MALL_PUBLIC_BASE_URL:https://example.invalid}`，具体为 `/admin-api/pay/notify/order`、`refund`、`transfer`；框架会追加渠道 ID。支付业务应用自己的订单/退款通知地址仍需在支付应用中配置，不能与渠道回调混淆。正式接入时核对 APISIX、渠道签名和应用配置。

支付应用标识为 `mall`。订单时间规则复用根 application.yaml：支付2小时、收货14天、评论7天。微信订单状态同步暂为false，快递查询client为not_provide；接入自己的服务配置后再启用。

仅 local 环境本次完成调整。其他环境需自行配置对应域名、渠道和交易参数。

## 已验证

- JDK21，`mvn -o -pl yudao-server -am package -Dmaven.test.skip=true` 构建成功，本次没有执行单元测试。
- 整包 `yudao-server.jar` 使用local配置启动成功，端口48080。
- 本机使用现有本地测试身份 GET `/app-api/trade/cart/list` 返回code=0。没有创建订单或支付。
- 本机和公网 GET `/app-api/product/category/list` 返回code=0。
- 公网购物车未携带登录态时返回401为预期行为；小程序应携带有效会员Token。
- 数据库对照74个DO显式映射表名复查：用户补充支付SQL后，74张映射表全部存在。本次不修改用户导入的SQL和数据。

## 支付配置复核

用户已补齐支付表，复查74张显式映射表均存在；租户1已存在启用的支付应用mall（ID1），其下有7条启用渠道记录。仅说明配置记录存在，不代表商户号、证书和密钥已经验证有效。

本机 GET `/admin-api/pay/order/page?pageNo=1&pageSize=1` 已返回code=0。没有发起实际支付、退款或转账；真实支付闭环需单独联调。

公网商城装修 GET `/app-api/promotion/diy-template/used` 返回code=0且有模板。

## 本次运行与IDEA后续启动

为验证打包结果，当前后端使用JAR进程运行（本轮启动PID19292），工作目录为仓库根目录，仍导入原有私有配置文件。日志位于本任务工作目录work/mall-server.out.log及mall-server.err.log。

后续从IDEA启动前，先停止这个JAR进程释放48080，刷新Maven项目，再运行YudaoServerApplication；不要在同一端口同时启动两份后端。
