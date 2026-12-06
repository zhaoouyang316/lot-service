# IoT + Guard 组合服务

本模块位于IoT父目录下，仅作为部署启动器，包含IoT设备业务和Guard回调/报告业务。业务代码仍属于原模块，不复制两套实现，也不让iot-server依赖guard-server。

## 目录与依赖

```text
yudao-module-iot/
  yudao-module-iot-api/
  yudao-module-iot-core/
  yudao-module-iot-server/          # IoT原业务实现及原独立入口
  yudao-module-iot-guard-server/    # 新组合启动器
      pom.xml                     # 依赖IoT、Guard普通JAR
      src/main/java/cn/iocoder/yudao/iotguard/
      src/main/resources/iot-guard.yaml
      config/iot-guard-local.properties.example
```

Guard仍在仓库根目录guard下，作为组合模块的Maven依赖，不搬迁源码。组合启动器是业务server实现依赖规则的装配层例外，其他业务模块仍只能依赖公开api。

## 产物和IDEA启动

- 主类：`cn.iocoder.yudao.iotguard.IotGuardServerApplication`。
- IDEA运行项：`IoT + Guard 组合服务`，已放在仓库根目录`.run/IoT-Guard-Server.run.xml`。
- 默认端口：48092，可用`IOT_GUARD_PORT`覆盖；原yudao-server的48080不变。
- 工作目录：仓库根目录，classpath缩短方式为ARGS_FILE。
- 可运行包：`target/iot-guard-server-exec.jar`；普通`iot-guard-server.jar`保留，不用于java -jar。

用户统一在IDEA启动、停止、重启，助手未启动新服务。先在IDEA重新加载Maven，确认运行项使用新模块。

在仓库根目录、JDK21环境下构建：

```powershell
mvn -pl yudao-module-iot/yudao-module-iot-guard-server -am package
```

部署时选择exec包。包中包含IoT与Guard实现，但不包含system-server、infra-server的业务实现；鉴权、租户、通知等仍通过公开契约访问外部服务。

## 配置来源

启动主类明确使用`spring.config.name=iot-guard`，只读取本模块iot-guard配置及显式外部配置，不复用依赖JAR中重名application.yaml/application-local.yaml。不要把依赖资源的偶然加载顺序当作配置。

1. 复制`config/iot-guard-local.properties.example`为独立的私有配置文件，配置MySQL master、TDengine、Redis、已有设备连接加密主密钥、供应商HTTP凭据。
2. `IOT_GUARD_CONFIG`指定配置绝对路径；未指定则读取当前工作目录`.iot-guard-local.properties`，该默认文件名已加入根目录.gitignore。
3. 示例所有敏感值均为环境变量占位，不含可用密钥；需要提供变量或在受控外部文件填值。没有自动复制旧私有文件或新生成加密密钥。
4. 当前适配器仍读取guard.zhongwuyun.*和guard.monitoring.*旧命名，本模块保留兼容；后续迁移命名须保留旧值和明确兼容期。
5. 三方MQTT连接地址/账号/加密密码仍从现有iot_third_party_connection读取。必须沿用相同解密主密钥。
6. 默认用Redis总线、TDengine，Kafka不新增为必需依赖。XXL-Job默认关闭，IoT内部Quartz与恢复任务沿用既有实现。
7. system/infra默认直连127.0.0.1:48081/48082，仅为配置默认值，不表示已存在这些进程。设置`IOT_GUARD_SYSTEM_URL`、`IOT_GUARD_INFRA_URL`为实际提供公共RPC契约的地址；同一现有聚合服务可提供两类契约，须确认其RPC端点真实可访问。
8. 默认关闭Nacos发现和配置加载。如使用发现，配置Nacos地址/鉴权、启用发现并把iot-guard.rpc.system-url/infra-url置空；如用Nacos配置，需要在自己管理的配置中显式导入，不复用别的服务私有配置。
9. 未来其他服务若按iot-server名称发现IoT公共API，需对齐注册名/远程URL/网关策略；默认组合服务名iot-guard-server不会自动成为iot-server别名。

## 路由与日志

- 保留`/admin-api/iot/**`、`/v2-pass/guard/report/notice`、`/v2-pass/guard/report/result`。
- 组合服务需要自己的MySQL、Redis、TDengine及外部system/infra服务，不等于无基础设施运行。
- 两张交互日志表及Guard收件箱需预先迁移；当前本机配置对应的日志表已创建，其他环境另行导入：
  - `guard/sql/mysql/guard_callback_inbox.sql`
  - `guard/sql/mysql/guard_integration_exchange_log.sql`
  - `yudao-module-iot/sql/mysql/iot_integration_exchange_log.sql`
- Guard和IoT依旧各写自己的表，拆库时按模块配置，不跨模块写表。
- 不新增前端日志页面、免登录日志查询或新的App业务接口。

## 装配保障

- 主类和RPC配置位于cn.iocoder.yudao.iotguard，避开原聚合/独立服务的module扫描。
- 组合扫描仅IoT与Guard业务包，排除原IoT启动类和旧IoT RPC注册配置。
- 独立Guard启动类及其RPC配置不在扫描范围，避免二次注册。
- 公共契约各注册一个唯一contextId的Feign代理，保留登录与租户透传；不开启Bean覆盖或循环引用来掩盖冲突。
- 两个交互日志Filter使用不同注册名。
- 新模块没有被加到yudao-server依赖，不会让原单体自动启动组合入口。

## 切换部署注意

在同一设备/连接集合下只保留一套IoT采集及恢复执行实例。正式切换前先停止旧聚合中的IoT执行或按部署配置明确禁用旧实例，再启动新组合服务；不得为测试直接与旧48080服务双跑同一批连接。

迁移时保留Redis库、键、总线命名空间、连接加密密钥和现有reportId。APISIX将所需IoT及Guard路径切换到新服务地址，外部URL不需要换；两条回调必须同时正确转发。当前未改APISIX、未停止旧服务、未发送新设备命令。

## 已验证与待验证

2026-11-02：组合模块Maven reactor打包成功；新增2项装配测试通过，验证11个远程契约无重复代理、两个日志组件共存、扫描边界与独立配置。相关日志持久化与监测/恢复测试同轮通过。

测试为隔离装配，没有启动真实组合服务，也没有调用真实system/infra/供应商。尚需用户IDEA加载配置后验收全服务启动、MySQL/Redis/TDengine、租户鉴权、外部RPC、回调网关转发、单一采集执行权和监测恢复；没有宣称完整独立拓扑已经通过。

遵循上级AGENTS.md、DEVELOPMENT_CONSTRAINTS.md；未经要求不提交推送，不启动用户后端。
