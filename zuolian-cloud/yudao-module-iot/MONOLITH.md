# IoT 单体开启与打包验证

更新日期：2026-10-28。

## 结论

当前项目已启用 IoT 业务模块，由 yudao-server 的 YudaoServerApplication 单体启动，端口48080。实际运行的是 Maven 打包后的 yudao-server.jar，已验证普通JAR聚合、Spring上下文、MySQL查询、Redis总线及TDengine初始化。

本轮对应《打包部署》3.2节 classifier方案、《单体框架约束》P0-07，以及《单体框架切换微服务》第8节。保留模块边界，聚合入口依赖server属于装配例外；没有让guard直接依赖IoT的Mapper/Service。

## 本次实际故障及修复

首次 Maven package 成功，但 java -jar 启动报 ApiErrorLogCommonApi 找不到实现。检查聚合包发现 system-server、infra-server 本身是Boot可执行包，业务类位于其内部BOOT-INF/classes；作为普通依赖嵌入后无法正常扫描。

解决方式是各被聚合业务模块保留普通主产物，Spring Boot插件额外生成exec分类的执行包：

```xml
<configuration>
    <classifier>exec</classifier>
</configuration>
```

已采用该策略的模块：system-server、infra-server、iot-server、guard-server。yudao-server自身继续生成可执行总包，不配置exec分类，不全局skip，也未打开全局Bean覆盖来掩盖缺少实现。

| 用途 | 产物 |
| --- | --- |
| 单体入口 | yudao-server/target/yudao-server.jar |
| 聚合依赖 | 各模块普通主JAR，业务类位于cn/...等常规路径 |
| 后续独立部署 | 各模块target/*-exec.jar，业务类位于BOOT-INF/classes |

切换此策略后，旧target中可能遗留原先的可执行主JAR，不能只改POM后复用旧产物。建议clean package；本次使用maven.jar.forceCreation=true强制重建，随后检查了总包内四个业务模块的真实结构。

## 本机配置

- yudao-server/pom.xml已启用yudao-module-iot-server普通依赖；IoT依赖分支排除Feign starter和Nacos discovery/config starter。
- 单体运行配置仍关闭Nacos注册与配置加载。其他已存在依赖路径仍可能携带Nacos JAR，不能把“排除IoT分支”写成“classpath不存在Nacos”。当前总包未包含OpenFeign starter。
- application.yaml已有yudao.iot.storage.type=tdengine，message-bus.type=redis，继续使用Redis，不要求新增Kafka。
- 修改的是yudao-server/src/main/resources/application-local.yaml，不是独立iot-server配置。
- TDengine数据源名tdengine；JDBC为jdbc:TAOS-WS://192.168.11.243:6041/ruoyi_vue_pro?varcharAsString=true&enableAutoReconnect=true。
- 用户名默认root，密码由IOT_TDENGINE_PASSWORD提供。仓库根目录.iot-local.properties已保存本机密码并被.gitignore排除；仓库内只提供config/iot-local.properties.example示例。
- local配置从工作目录加载optional:file:./.iot-local.properties。IDEA和终端均从仓库根目录运行；也可直接设置同名环境变量。
- 已提供.run/YudaoServer-IoT.run.xml：入口YudaoServerApplication、模块yudao-server、工作目录PROJECT_DIR、ARGS_FILE缩短命令行。
- prod/dev需要配置其自己的tdengine数据源与密钥，不假定local配置自动适用于生产。

## 构建与启动

在仓库根目录使用JDK21：

```powershell
# 正常构建，发布时执行必要测试
mvn -pl yudao-server -am clean package

# 本轮构建与外部环境启动验收所用命令；跳过测试执行不代表完整测试验收
mvn -o -pl yudao-server -am package "-DskipTests" "-Dmaven.jar.forceCreation=true"

java -Dfile.encoding=UTF-8 -jar yudao-server/target/yudao-server.jar
```

启动类为cn.iocoder.yudao.server.YudaoServerApplication。IDEA重启前停止目前的48080进程，避免端口占用。独立服务启动时选择对应exec包，配置其MySQL、Redis、TDengine和Nacos，不能用普通主JAR执行java -jar。

## 已验证证据

- 构建运行JDK21.0.12.1，编译target17；未改变Java目标或升级BOM。
- Maven reactor BUILD SUCCESS。
- 总包内system/infra/iot/guard均为普通JAR，业务类不嵌套在各自BOOT-INF/classes。
- YudaoServerApplication启动成功，48080监听。
- MySQL测试实例为5.7.31；已有IoT表，15个实体的直接持久化字段检查未发现缺失，没有重跑带DROP的初始化SQL。
- 动态数据源加载master、slave、tdengine；Redis连接成功，创建IoT Redis消息总线。
- IoT Quartz Scheduler初始化完成。
- TDengine通过项目JDBC及Druid连接池完成device_message超级表创建；IotStorageInitRunner报告TDENGINE初始化完成。
- GET /v3/api-docs/iot返回103个接口路径。
- 使用现有local测试鉴权配置，产品分页与设备分页业务code=0；无身份请求业务code=401。没有为验证而新增免登录规则。
- GET /admin-api/iot/device/message/page通过业务层查询返回code=0、total=0。当前设备无历史数据，不把空列表声称为实测设备上报成功。
- 既有GET /v2-pass/guard/test/ping仍返回code=0。
- git diff --check通过。

## 仍需后续验收

- 当前仅启用IoT业务server；未把IoT协议gateway聚合进来，也未将中物云MQTT自动转换为IoT物模型消息。
- 已有产品的属性历史表需要按官方文档执行发布/同步物模型；本轮未批量修改现有21个产品的物模型或生成模拟业务历史。
- 单体启动通过不代表完整微服务拓扑验收通过。独立exec产物已生成，但尚未启动完整Nacos/Feign远程拓扑、演练消费者交接与多实例故障恢复。
- 没有修改已有ClickHouse数据，没有执行数据库版本升级、生产部署或Git提交推送。

## 依据

<!-- - https://cloud.iocoder.cn/iot/build/#_2-第二步-搭建时序数据库 -->
<!-- - https://cloud.iocoder.cn/quick-start/#_8-单体启动模式 -->
- 本地《单体框架约束》《打包部署》《单体框架切换微服务》与本轮真实构建、归档检查、启动日志和HTTP验收。
