# IM双部署说明

已在yudao-server增加im-server普通JAR依赖。IM打包同时保留普通JAR和-exec.jar，独立入口ImServerApplication。

聚合配置yudao.im.rpc.enabled=false，使用已装配System/Infra本地API；独立默认true，调用AdminUserApi和WebSocketSenderApi的Feign。注意现IM推送依赖Infra WebSocket，独立部署需同时可访问System/Infra及其服务发现，不是IM独自承担全部WebSocket宿主。

独立运行：java -jar yudao-module-im-server-exec.jar --spring.profiles.active=local。先配置正确Nacos、MySQL、Redis、内部服务地址与权限，不使用仓库示例连接作为生产配置。

当前业务库未发现im_表；不能使用src/test/resources/sql/create_tables.sql（H2测试SQL）直接建MySQL库。须取得匹配源码版本的正式MySQL IM初始化/增量SQL再导入。菜单1418 /im已恢复visible=1，其他隐藏菜单保持原样，重新登录重新加载菜单。

当前启用不迁移Guard设备推送，不更改体征链路。后端仍由用户IDEA启动。未完成真实独立/聚合启动及聊天端到端验收；编译打包不能代替运行验证。
