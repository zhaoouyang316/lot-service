package cn.iocoder.yudao.module.iot.service.vendor.weisensing;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.module.iot.controller.admin.device.vo.device.IotDeviceSaveReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.device.WeisensingDeviceCreateReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.device.WeisensingDevicePageReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.device.WeisensingDeviceRespVO;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.device.WeisensingDeviceUpdateReqVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing.WeisensingDeviceInfoDO;
import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.product.IotProductMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.vendor.weisensing.WeisensingDeviceInfoMapper;
import cn.iocoder.yudao.module.iot.service.device.IotDeviceService;
import cn.iocoder.yudao.module.iot.service.product.IotProductService;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingPayloadParsers;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.server.WeisensingDeviceRegistry;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.server.WeisensingSessionRegistry;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.PRODUCT_NOT_EXISTS;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.WEISENSING_DEVICE_NOT_EXISTS;
import cn.iocoder.yudao.module.iot.enums.product.IotProductDeviceTypeEnum;
import cn.iocoder.yudao.module.iot.core.enums.IotProtocolTypeEnum;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.WEISENSING_DEVICE_SC_EXISTS;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.WEISENSING_PRODUCT_TYPE_INVALID;

/**
 * 维森设备 Admin 服务（§8.1）：录入/维护走通用 iot_device 能力（复用校验、initDevice；
 * deviceType=0 直连设备不触发中物云注册设备快照通知），本层补维森特有语义——SC 唯一友好提示、
 * external_device_id 身份、识别/在线缓存联动；查询侧两步装配（iot_device + device_info + SessionRegistry 在线）。
 *
 * <p>设备主档复用 iot_device（device_type=0 直连设备 + external_device_id=SC：私有 TCP 协议
 * 直连 48092，非三方云中转，与中物云链路天然隔离，IOT-18/§7.6）；SC 唯一性为应用层校验
 * （uk_third_party_external 对 NULL connection 不生效）。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: IotDeviceService/IotDeviceMapper（通用设备域）、IotProductService、
 *               WeisensingDeviceInfoMapper（上报留存）、WeisensingDeviceRegistry（识别缓存失效）、
 *               WeisensingSessionRegistry（TCP 在线）
 * idempotency: create 的 SC 查重后 createDevice 幂等；delete 重复调抛设备不存在
 * failure: 常规业务异常（错误码 1-050-015 段）
 * verification: WeisensingDeviceServiceTest（全假依赖：SC 查重/在线装配/录入失效缓存/产品过滤门禁）
 */
@Slf4j
@Service
@Validated
public class WeisensingDeviceService {

    @Resource
    private IotDeviceMapper deviceMapper;
    @Resource
    private WeisensingDeviceInfoMapper deviceInfoMapper;
    @Resource
    private IotProductMapper productMapper;
    @Resource
    private IotDeviceService deviceService;
    @Resource
    private IotProductService productService;
    @Resource
    private WeisensingDeviceRegistry deviceRegistry;
    @Resource
    private WeisensingSessionRegistry sessionRegistry;

    /** 录入维森设备（SC + 产品；「设备先上电、后台后录入」场景录入后即时恢复识别，§5.2）。 */
    public Long createWeisensingDevice(WeisensingDeviceCreateReqVO reqVO) {
        // SC 唯一（应用层；命中给友好提示而非 DB 冲突 500）
        if (deviceMapper.selectWeisensingBySc(reqVO.getSc()) != null) {
            throw exception(WEISENSING_DEVICE_SC_EXISTS);
        }
        IotProductDO product = productService.getProduct(reqVO.getProductId());
        if (product == null) {
            throw exception(PRODUCT_NOT_EXISTS);
        }
        if (!Objects.equals(product.getDeviceType(), IotProductDeviceTypeEnum.DIRECT.getType())) {
            throw exception(WEISENSING_PRODUCT_TYPE_INVALID);
        }
        // 复用通用设备创建：名称同产品唯一/分组/序列号校验 + initDevice（productKey/state/secret）；
        // deviceType=0 直连设备不触发 registeredDevicesChanged（中物云快照仅管三方设备）
        IotDeviceSaveReqVO saveReqVO = new IotDeviceSaveReqVO();
        saveReqVO.setDeviceName(reqVO.getDeviceName());
        saveReqVO.setNickname(reqVO.getNickname());
        saveReqVO.setProductId(reqVO.getProductId());
        Long deviceId = deviceService.createDevice(saveReqVO);
        // 通用 VO 不含 externalDeviceId：补 SC 身份（MP 非 null 更新策略仅写该列，两步写入无中间可见态：
        // 识别门禁只认 SC → 该行在补 SC 前不会被 resolve 命中）
        IotDeviceDO patch = new IotDeviceDO();
        patch.setId(deviceId);
        patch.setExternalDeviceId(reqVO.getSc());
        deviceMapper.updateById(patch);
        // 失效宽限期负缓存/已知缓存：录入即时生效（§12-Q7）
        deviceRegistry.invalidate(Long.parseLong(reqVO.getSc()));
        log.info("[维森设备录入] deviceId={} sc={} productId={}", deviceId, reqVO.getSc(), reqVO.getProductId());
        return deviceId;
    }

    /** 更新维森设备（名称/产品/SC 为身份字段不可改，§8.1；nickname/serialNumber 走通用 update）。 */
    public void updateWeisensingDevice(WeisensingDeviceUpdateReqVO reqVO) {
        IotDeviceDO device = validateWeisensingDeviceExists(reqVO.getId());
        IotDeviceSaveReqVO saveReqVO = new IotDeviceSaveReqVO();
        saveReqVO.setId(reqVO.getId());
        saveReqVO.setNickname(reqVO.getNickname());
        saveReqVO.setSerialNumber(reqVO.getSerialNumber());
        deviceService.updateDevice(saveReqVO);
        invalidateRegistry(device);
    }

    public void deleteWeisensingDevice(Long id) {
        IotDeviceDO device = validateWeisensingDeviceExists(id);
        deviceService.deleteDevice(id);
        invalidateRegistry(device);
    }

    /** 分页（联 device_info 上报留存 + 当前进程 TCP 在线，§8.1；产品集合过滤防混入其它直连厂商设备）。 */
    public PageResult<WeisensingDeviceRespVO> getWeisensingDevicePage(WeisensingDevicePageReqVO reqVO) {
        PageResult<IotDeviceDO> page = deviceMapper.selectWeisensingPage(reqVO, weisensingProductIds());
        return new PageResult<>(assemble(page.getList()), page.getTotal());
    }

    /** 详情（非维森设备返回 null，与通用 get 语义一致；直连设备 deviceType=0 且产品 protocol_type=weisensing，
     * 中控/云帆等其它直连厂商设备不返回——设备列表「维护」跳转的 get?id= 亦走此门禁）。 */
    public WeisensingDeviceRespVO getWeisensingDevice(Long id) {
        IotDeviceDO device = deviceMapper.selectById(id);
        if (device == null || !Objects.equals(device.getDeviceType(), IotProductDeviceTypeEnum.DIRECT.getType())) {
            return null;
        }
        if (!weisensingProductIds().contains(device.getProductId())) {
            return null;
        }
        return assemble(List.of(device)).get(0);
    }

    /** 当前 TCP 在线设备（SessionRegistry 快照反查，§8.1；产品集合过滤镜像分页防御）。 */
    public List<WeisensingDeviceRespVO> getOnlineDevices() {
        Set<Long> onlineScs = sessionRegistry.onlineScs();
        if (onlineScs.isEmpty()) {
            return List.of();
        }
        List<String> scStrings = onlineScs.stream().map(String::valueOf).toList();
        return assemble(deviceMapper.selectListWeisensingByScs(scStrings, weisensingProductIds()));
    }

    // ---------- 内部 ----------

    /** [IOT-DEPLOY] 维森产品集合（protocol_type=weisensing，产品数量级小按次查不缓存；
     * 分页/详情/改删门禁共用，避免维森维护页混入/误删其它直连厂商设备）。 */
    private List<Long> weisensingProductIds() {
        List<IotProductDO> products = productMapper.selectListByProtocolType(IotProtocolTypeEnum.WEISENSING.getType());
        if (products == null) { // 测试 mock 默认返回 null；空集合等价于无维森产品，全部拦截
            return List.of();
        }
        return products.stream().map(IotProductDO::getId).toList();
    }

    private IotDeviceDO validateWeisensingDeviceExists(Long id) {
        IotDeviceDO device = deviceMapper.selectById(id);
        if (device == null || !Objects.equals(device.getDeviceType(), IotProductDeviceTypeEnum.DIRECT.getType())
                || !weisensingProductIds().contains(device.getProductId())) {
            throw exception(WEISENSING_DEVICE_NOT_EXISTS);
        }
        return device;
    }

    private void invalidateRegistry(IotDeviceDO device) {
        if (device.getExternalDeviceId() == null) {
            return;
        }
        try {
            deviceRegistry.invalidate(Long.parseLong(device.getExternalDeviceId()));
        } catch (NumberFormatException ignored) {
            // 脏数据 SC 非数字：跳过失效（resolve 天然不命中，无需处理）
        }
    }

    private List<WeisensingDeviceRespVO> assemble(List<IotDeviceDO> devices) {
        if (devices.isEmpty()) {
            return List.of();
        }
        Set<Long> onlineScs = sessionRegistry.onlineScs();
        Map<Long, WeisensingDeviceInfoDO> infoMap = deviceInfoMapper
                .selectListByDeviceIds(devices.stream().map(IotDeviceDO::getId).toList())
                .stream()
                .collect(Collectors.toMap(WeisensingDeviceInfoDO::getDeviceId, Function.identity(), (a, b) -> a));
        return devices.stream().map(device -> {
            WeisensingDeviceRespVO respVO = BeanUtils.toBean(device, WeisensingDeviceRespVO.class);
            respVO.setScCode(device.getExternalDeviceId());
            respVO.setOnline(isOnline(device.getExternalDeviceId(), onlineScs));
            WeisensingDeviceInfoDO info = infoMap.get(device.getId());
            if (info != null) {
                respVO.setAppVersion(info.getAppVersion());
                respVO.setAppVersionText(info.getAppVersion() == null ? null
                        : WeisensingPayloadParsers.formatVersion(info.getAppVersion()));
                respVO.setBootVersion(info.getBootVersion());
                respVO.setNetworkType(info.getNetworkType());
                respVO.setWifiSsid(info.getWifiSsid());
                respVO.setServerAddress(info.getServerAddress());
                respVO.setServerPort(info.getServerPort());
                respVO.setLastHeartbeatTime(info.getLastHeartbeatTime());
            }
            return respVO;
        }).toList();
    }

    private static boolean isOnline(String scCode, Set<Long> onlineScs) {
        if (scCode == null) {
            return false;
        }
        try {
            return onlineScs.contains(Long.parseLong(scCode));
        } catch (NumberFormatException e) {
            return false; // 脏数据 SC：按离线
        }
    }
}
