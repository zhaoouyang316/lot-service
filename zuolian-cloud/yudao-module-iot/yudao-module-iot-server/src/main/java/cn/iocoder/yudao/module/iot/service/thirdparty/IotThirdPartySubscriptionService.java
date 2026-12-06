package cn.iocoder.yudao.module.iot.service.thirdparty;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.iot.api.guard.IotGuardDeviceApi.Subscription;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.thirdparty.IotThirdPartyConnectionDO;
import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.product.IotProductMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.thirdparty.IotThirdPartyConnectionMapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.Objects;

/** [IOT-DEPLOY] IoT owns subscription configuration in MySQL in both deployment modes.
 * Guard invokes the public API after member-device binding. A connection row lock serializes
 * additions with admin edits. Collector reconciliation owns broker subscription/leases/retries;
 * this operation never sends monitoring commands or fabricates device activation. */
@Service
public class IotThirdPartySubscriptionService {
    @Resource private IotDeviceMapper devices;
    @Resource private IotProductMapper products;
    @Resource private IotThirdPartyConnectionService connections;
    @Resource private IotThirdPartyConnectionMapper connectionMapper;
    @Resource private IotRegisteredDeviceRealtime registeredRealtime;

    @Transactional(rollbackFor = Exception.class)
    public Subscription ensure(Long id) {
        long tenant = TenantContextHolder.getRequiredTenantId();
        var device = devices.selectById(id);
        if (device == null || !Objects.equals(device.getTenantId(), tenant))
            throw new ServiceException(404, "设备不存在");
        if (!Objects.equals(device.getDeviceType(), 3)) return new Subscription(id, null, false, "SKIPPED");
        var product = products.selectById(device.getProductId());
        if (product == null || !Objects.equals(product.getTenantId(), tenant)
                || !Objects.equals(product.getDeviceType(), 3) || product.getThirdPartyConnectionId() == null)
            throw new ServiceException(400, "三方产品尚未绑定来源连接");
        var config = connections.lock(product.getThirdPartyConnectionId());
        if (!Objects.equals(config.getTenantId(), tenant)) throw new ServiceException(403, "三方连接租户不匹配");
        if (!"zhongwuyun".equals(config.getAdapterType())) return new Subscription(id, config.getId(), false, "SKIPPED");
        if (device.getThirdPartyConnectionId() != null && !Objects.equals(device.getThirdPartyConnectionId(), config.getId()))
            throw new ServiceException(409, "设备来源与产品连接不一致，请核对设备配置");
        String serial = device.getExternalDeviceId();
        if (serial == null || serial.isBlank()) serial = device.getDeviceName();
        if (serial == null || !serial.matches("[A-Za-z0-9_.:-]{1,128}"))
            throw new ServiceException(400, "供应商设备编号无效");
        var ids = IotThirdPartyConnectionService.devices(config.getDeviceIds());
        boolean added = ids.add(serial);
        if (ids.size() > 100) throw new ServiceException(400, "三方连接最多允许100台设备，请调整连接配置");
        if (added) connectionMapper.updateById(new IotThirdPartyConnectionDO()
                .setId(config.getId()).setDeviceIds(String.join(",", ids)));
        if (device.getThirdPartyConnectionId() == null || device.getExternalDeviceId() == null || device.getExternalDeviceId().isBlank())
            devices.updateById(new IotDeviceDO().setId(id).setThirdPartyConnectionId(config.getId()).setExternalDeviceId(serial));
        // changed() reloads only after commit; its Redis hint also reaches other deployments.
        registeredRealtime.changed();
        String state = Objects.equals(product.getStatus(), 1) && Objects.equals(config.getStatus(), 0)
                ? "PENDING" : "WAITING_ENABLED";
        return new Subscription(id, config.getId(), added, state);
    }
}
