# IoT ClickHouse 兼容适配

更新：2026-10-28。目标服务器版本由用户提供：22.8.5.29。

## 范围和结论

现有IoT模块已有IotDevicePropertyDAO、IotDeviceMessageDAO两条存储接口，新增ClickHouse实现即可覆盖其属性历史和设备消息业务调用，不必重写Controller/Service。配置使用yudao.iot.storage.type=clickhouse；默认仍为tdengine。本轮没有启用根单体的IoT依赖、修改实际数据库或部署服务。

这是一套DAL适配包（dal/clickhouse、framework/clickhouse），不是另一个微服务。接口目前归属于iot-server，直接另建依赖server的“插件模块”再被server引用会形成循环；需要独立发布插件时，应先提取存储SPI，再拆Maven模块。小享守护业务仍归guard，不能从guard跨模块调用这些DAO。

“兼容当前IoT业务接口”不等于“实现TDengine数据库全部能力”，也不等于所有指标都更强。数据库性能、TTL、特定时序函数、流计算、订阅、复制集群等需分别评估，不能自动继承到适配层。

## 已实现的接口范围

| 接口能力 | 实现方式/限制 |
| --- | --- |
| 初始化 | 验证服务器22.8及以上、命名数据源、表字段/引擎/排序键/分区键；不自动建数据库 |
| 产品属性表定义 | 每产品一张长表，固定结构；不为每个属性新增物理列 |
| 产品属性表删除 | DROP TABLE IF EXISTS，删除产品时会删除该产品历史，调用方须遵循原业务权限 |
| 属性写入 | 本次有效非null属性批量绑定写入，稀疏属性分开存储 |
| 属性历史 | 设备/属性/时间范围过滤，ts倒序，FINAL查询去重 |
| 消息写入 | 完整payload JSON字符串及筛选列，不依赖22.8实验JSON类型 |
| 消息分页 | 保留原接口筛选字段及不按req.times过滤的行为；按ts DESC,id DESC稳定排序 |
| requestIds关联查询 | 忽略null、去重；reply为null或空集合不查库 |
| 消息总数/按小时统计 | FINAL后统计，空方向不计上/下行，时间桶为epoch整点 |

所有值使用JDBC参数绑定；动态表名只允许正Long产品编号。缺少clickhouse命名数据源时直接失败，不回落MySQL/master。读操作只有ClickHouse SQLException错误码60按缺表处理，连接/权限/缺列等错误不冒充空结果。

## 存储语义差异

### 属性长表

表名iot_product_property_{productId}，列为ts Int64、device_id Int64、identifier String、report_time Nullable(Int64)、value_json String；属性名沿用中立字段归一化规则，值以JSON文本编码保留数字、字符串等业务类型。Service原有属性校验/转换继续执行。

ReplacingMergeTree排序键(device_id,ts,identifier)，避免同毫秒仅上报一部分属性时抹去其他属性。JSON文本不等于新版JSON列类型，也不保证各种属性分析可直接按强类型列高效扫描。

与TDengine/IoTDB宽表相比：删除物模型属性或改变类型不会自动DROP历史列/清空旧数据，而是保留原始历史，因此同一属性历史可能含不同时期的业务类型。若需要与原存储完全相同的历史删除或类型重建行为，需明确迁移规则，当前不擅自清理。删除产品表仍会删该产品全部历史。

### 消息身份与去重

表名iot_device_message，ReplacingMergeTree排序键(device_id,ts,id)。同设备同毫秒不同id均保留，与TDengine当前消息身份一致；与IoTDB的(device_id,time)整行替换行为不同。

分区使用intDiv(ts,2592000000)，即epoch起固定30天桶，不是自然月。相同逻辑键必定落入同一分区。

ReplacingMergeTree没有唯一约束。本适配所有读、计数及统计显式FINAL，使未后台合并的重复行按引擎规则归并；仍不等于事务表或可靠任务收件箱。无版本列时按物理插入/合并顺序替换，不承诺多节点并发的因果“最后写入”。回调、订单、告警处置等关键业务继续使用MySQL唯一键及事务。

分页总数与列表是两次查询，并发写入时不是同一个快照；与其他后端一样，不承诺跨查询事务快照。FINAL有开销，性能必须在22.8实际负载下验证。

## 依赖和配置

JDBC初始候选锁定com.clickhouse:clickhouse-jdbc:0.3.2-patch11，与旧服务器基线配套；不是“当前最新版”推荐。该官方历史版本文档列明支持20.7及以上。JDK21、Hikari和实际22.8内核的组合仍需实库验收，后续升级驱动应重新验证，不盲目跟随最新版：

- [该版本官方README](https://raw.githubusercontent.com/ClickHouse/clickhouse-java/v0.3.2-patch11/README.md)
- [ReplacingMergeTree官方文档](https://clickhouse.com/docs/engines/table-engines/mergetree-family/replacingmergetree)

合并config/application-clickhouse.example.yaml到自己的配置。示例IOT_CLICKHOUSE_URL应显式包含已创建的独立数据库，例如jdbc:clickhouse:http://HOST:8123/iot_telemetry；用户名/密码用私有环境或Nacos配置，不拼入日志或源码。保留原MySQL master和Redis，选择ClickHouse后不需要配置/连接TDengine、IoTDB数据源。

当前只创建本地ReplacingMergeTree表，不自动配置ON CLUSTER、ReplicatedReplacingMergeTree或Distributed。先固定单个写入/查询节点；如果是集群、负载均衡或云服务，必须先明确副本/分片、读写一致性和DDL分发再扩展，不能把本地表放到任意节点轮询后视为集群兼容。

属性每次上报的多个有效属性合并为JDBC批次，消息当前同步写入。不能据此宣称已做高吞吐优化；高频小批量需压测parts/merge压力。后续启用服务端async_insert时须保留wait_for_async_insert=1等可靠确认，并验证22.8实际行为；本轮不擅自设置异步缓存、Kafka或周期OPTIMIZE。

## 验证和验收

本机已完成IoT编译。IotClickHouseAdapterTest 4项离线测试覆盖：命名数据源防回落、缺表错误码分类、稀疏属性参数绑定及归一化冲突、分页/总数FINAL及恶意筛选值绑定。结合既有Service/工具回归共50通过，真实库测试1项默认跳过。

没有连接信息，也没有本机Docker；尚未在真实22.8.5.29执行DDL、写入、去重、查询、吞吐、恢复测试。因此状态是“适配代码及离线验证完成，22.8实库验收待执行”，不是“已证明完全替代TDengine”。

实库测试IotClickHouseLiveTest使用单独且初始为空的iot_clickhouse_test_*数据库，拒绝业务库/默认库。运行后会创建并清理该测试库内的两个测试表，不删除数据库；请勿指向共享测试库。

环境变量：IOT_CH_TEST_URL、IOT_CH_TEST_USERNAME、IOT_CH_TEST_PASSWORD。

```text
mvn -pl yudao-module-iot/yudao-module-iot-server -am test "-Dtest=IotClickHouseLiveTest" "-Diot.clickhouse.live-test=true" "-Dsurefire.failIfNoSpecifiedTests=false"
```

验收内容包含：缺表读、同毫秒稀疏属性、重复写去重、同毫秒不同消息保留、JSON/null回读、分页、关联查询、小时统计，以及未合并/合并后的计数一致。当前真实测试还需按实际集群拓扑补充并发、故障、重启及性能验收。

## 单体接入

iot-server主产物保留普通JAR，exec classifier用于独立启动，避免将可执行Boot包当成聚合库。根yudao-server已启用IoT依赖，当前使用TDengine，并已完成MySQL业务表核对、Redis消息总线及单体上下文启动验收，详见MONOLITH.md。切换为ClickHouse时仍需配置同名数据源并完成真实库与上下文验收。仅本存储适配不能代表完整IoT模块已接入单体，更不能代表中物云MQTT已经自动转换成IoT物模型消息。

补充构建验证：IoT模块打包通过；普通JAR保留常规类路径，独立启动exec包包含ClickHouse适配类与候选JDBC驱动。git diff --check通过。以上不代替真实数据库验收。
