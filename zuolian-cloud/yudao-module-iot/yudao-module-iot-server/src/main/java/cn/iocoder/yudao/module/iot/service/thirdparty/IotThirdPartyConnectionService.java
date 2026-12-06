package cn.iocoder.yudao.module.iot.service.thirdparty;

import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.module.iot.controller.admin.thirdparty.vo.IotThirdPartyConnectionSaveReqVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.thirdparty.IotThirdPartyConnectionDO;
import cn.iocoder.yudao.module.iot.dal.mysql.product.IotProductMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.thirdparty.IotThirdPartyConnectionMapper;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.util.*;

@Service
public class IotThirdPartyConnectionService {
    @Resource private IotThirdPartyConnectionMapper mapper;
    @Resource private IotProductMapper products;
    @Resource private IotThirdPartySecretCodec secrets;
    /** [IOT-DEPLOY] 2026-11-23 及时优订阅同步（P2，设计稿 §6.4）：弱依赖，jsy 未启用时无 Bean（IOT-18）。 */
    @Resource private org.springframework.beans.factory.ObjectProvider<cn.iocoder.yudao.module.iot.service.thirdparty.jsy.JsySubscriptionSyncService> jsySubscriptionSync;

    private void jsySubscriptionSaved(Long connectionId, boolean created) {
        if (jsySubscriptionSync == null) return;
        var sync = jsySubscriptionSync.getIfAvailable();
        if (sync != null) sync.submitConnectionSaved(connectionId, created);
    }

    public static RuntimeException invalid(String message) {
        return new cn.iocoder.yudao.framework.common.exception.ServiceException(400, message);
    }

    public IotThirdPartyConnectionDO get(Long id) {
        IotThirdPartyConnectionDO c = mapper.selectById(id);
        if (c == null) throw invalid("三方连接不存在");
        return c;
    }

    public List<IotThirdPartyConnectionDO> list(String name) {
        return mapper.selectList(
                new LambdaQueryWrapper<IotThirdPartyConnectionDO>()
                        .like(
                                name != null && !name.isBlank(),
                                IotThirdPartyConnectionDO::getName,
                                name)
                        .orderByDesc(IotThirdPartyConnectionDO::getId));
    }

    public static Set<String> devices(String ids) {
        Set<String> result = new LinkedHashSet<>();
        for (String id : ids.split("[,，\\s]+")) {
            if (id.isBlank()) continue;
            if (!id.matches("[A-Za-z0-9_.:-]{1,128}")) throw invalid("设备号仅支持字母、数字及_.:-");
            result.add(id);
        }
        if (result.isEmpty() || result.size() > 100) throw invalid("允许设备数量应为1到100台");
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long save(IotThirdPartyConnectionSaveReqVO req) {
        // [IOT-DEPLOY] 2026-11-14 及时优（jsy）分支：HTTP 回调通道，baseUrl 复用 brokerUri（http/https），
        // 凭据 appSecret（password 字段）+ callbackSecret；纯新增分支，中物云逻辑不变（IOT-18，Q10 授权）。
        if ("jsy".equals(req.getAdapterType())) return saveJsy(req);
        if (!"zhongwuyun".equals(req.getAdapterType())) throw invalid("当前仅支持中物云或及时优适配器");
        URI u;
        try {
            u = URI.create(req.getBrokerUri());
        } catch (Exception e) {
            throw invalid("MQTT地址格式不正确");
        }
        if (!Set.of("tcp", "ssl").contains(u.getScheme())
                || u.getHost() == null
                || u.getUserInfo() != null
                || u.getQuery() != null
                || u.getFragment() != null
                || (u.getPath() != null && !u.getPath().isEmpty())
                || u.getPort() < 1) throw invalid("MQTT地址请使用tcp://主机:端口或ssl://主机:端口，凭据单独填写");
        IotThirdPartyConnectionDO old = req.getId() == null ? null : lock(req.getId());
        if (old == null && (req.getPassword() == null || req.getPassword().isBlank()))
            throw invalid("新增连接必须填写密码");
        var row = BeanUtils.toBean(req, IotThirdPartyConnectionDO.class);
        row.setDeviceIds(String.join(",", devices(req.getDeviceIds())));
        row.setTemplateVersion("zhongwuyun-v2");
        row.setPasswordEncrypted(
                req.getPassword() == null || req.getPassword().isBlank()
                        ? old.getPasswordEncrypted()
                        : secrets.encrypt(req.getPassword()));
        if (old == null) {
            mapper.insert(row);
        } else {
            mapper.updateById(row);
        }
        return row.getId();
    }

    /** [IOT-DEPLOY] 及时优连接保存：baseUrl 复用 brokerUri 列（http/https），凭据加密落库（IOT-08）。 */
    private Long saveJsy(IotThirdPartyConnectionSaveReqVO req) {
        URI u;
        try {
            u = URI.create(req.getBrokerUri());
        } catch (Exception e) {
            throw invalid("及时优平台地址格式不正确");
        }
        if (!Set.of("http", "https").contains(u.getScheme())
                || u.getHost() == null
                || u.getUserInfo() != null
                || u.getQuery() != null
                || u.getFragment() != null)
            throw invalid("及时优平台地址请使用 http(s)://主机/路径，凭据单独填写");
        IotThirdPartyConnectionDO old = req.getId() == null ? null : lock(req.getId());
        if (old == null && (req.getPassword() == null || req.getPassword().isBlank()))
            throw invalid("新增连接必须填写 appSecret（密码字段）");
        if (old == null && (req.getCallbackSecret() == null || req.getCallbackSecret().isBlank()))
            throw invalid("新增连接必须填写回调验签密钥（callbackSecret）");
        var row = BeanUtils.toBean(req, IotThirdPartyConnectionDO.class);
        row.setDeviceIds(String.join(",", devices(req.getDeviceIds())));
        row.setTemplateVersion("jsy-health-device-v1");
        row.setPasswordEncrypted(
                req.getPassword() == null || req.getPassword().isBlank()
                        ? old.getPasswordEncrypted()
                        : secrets.encrypt(req.getPassword()));
        row.setCallbackSecretEncrypted(
                req.getCallbackSecret() == null || req.getCallbackSecret().isBlank()
                        ? (old == null ? null : old.getCallbackSecretEncrypted())
                        : secrets.encrypt(req.getCallbackSecret()));
        if (old == null) {
            mapper.insert(row);
        } else {
            mapper.updateById(row);
        }
        // [IOT-DEPLOY] 2026-11-23 订阅同步钩子（P2，设计稿 §6.4）：新增→创建订阅；更新→更新回调配置。
        // 事务提交后异步执行；失败由对账补齐，不阻断连接保存（IOT-14）。
        jsySubscriptionSaved(row.getId(), old == null);
        return row.getId();
    }

    /** 只验证供应商账号能否连接，不订阅、不启动检测、不创建任何设备。 */
    public void testConnection(Long id) {
        var config = get(id);
        // [IOT-DEPLOY] 2026-11-14 及时优是 HTTP 回调通道，无 MQTT 探针语义（纯新增守卫）。
        if ("jsy".equals(config.getAdapterType())) throw invalid("及时优为 HTTP 回调通道，不支持 MQTT 连接测试");
        org.eclipse.paho.client.mqttv3.MqttClient client = null;
        char[] password = null;
        try {
            client =
                    new org.eclipse.paho.client.mqttv3.MqttClient(
                            config.getBrokerUri(),
                            "iot3-probe-" + java.util.UUID.randomUUID().toString().substring(0, 12),
                            new org.eclipse.paho.client.mqttv3.persist.MemoryPersistence());
            var options = new org.eclipse.paho.client.mqttv3.MqttConnectOptions();
            options.setCleanSession(true);
            options.setConnectionTimeout(5);
            if (config.getUsername() != null && !config.getUsername().isBlank())
                options.setUserName(config.getUsername());
            password = secrets.decrypt(config.getPasswordEncrypted()).toCharArray();
            options.setPassword(password);
            client.connect(options);
        } catch (Exception e) {
            throw invalid("MQTT连接测试失败，请检查地址、账号密码、TLS及网络（" + e.getClass().getSimpleName() + "）");
        } finally {
            if (password != null) java.util.Arrays.fill(password, '\0');
            if (client != null)
                try {
                    if (client.isConnected()) client.disconnectForcibly(0, 1000);
                    client.close();
                } catch (Exception ignored) {
                }
        }
    }

    public IotThirdPartyConnectionDO lock(Long id) {
        var c =
                mapper.selectOne(
                        new LambdaQueryWrapper<IotThirdPartyConnectionDO>()
                                .eq(IotThirdPartyConnectionDO::getId, id)
                                .last("FOR UPDATE"));
        if (c == null) throw invalid("三方连接不存在");
        return c;
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        IotThirdPartyConnectionDO config = lock(id);
        if (products.selectCount(IotProductDO::getThirdPartyConnectionId, id) > 0)
            throw invalid("连接已被产品引用，请先解除绑定");
        // [IOT-DEPLOY] 2026-11-23 删除前触发订阅取消（快照含凭据；事务提交后异步执行，设计稿 §6.4）。
        if ("jsy".equals(config.getAdapterType()) && jsySubscriptionSync != null) {
            var sync = jsySubscriptionSync.getIfAvailable();
            if (sync != null) sync.submitConnectionDeleted(config);
        }
        mapper.deleteById(id);
    }
}
