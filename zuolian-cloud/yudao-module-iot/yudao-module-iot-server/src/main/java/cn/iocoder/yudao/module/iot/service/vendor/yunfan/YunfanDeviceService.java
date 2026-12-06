package cn.iocoder.yudao.module.iot.service.vendor.yunfan;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.module.iot.controller.admin.device.vo.device.IotDeviceSaveReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.device.YunfanDeviceCreateReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.device.YunfanDevicePageReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.device.YunfanDeviceRespVO;
import cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.device.YunfanDeviceUpdateReqVO;
import cn.iocoder.yudao.module.iot.core.enums.device.IotDeviceStateEnum;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO;
import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.product.IotProductMapper;
import cn.iocoder.yudao.module.iot.enums.product.IotProductDeviceTypeEnum;
import cn.iocoder.yudao.module.iot.service.device.IotDeviceService;
import cn.iocoder.yudao.module.iot.service.product.IotProductService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;

import java.util.List;
import java.util.Objects;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.PRODUCT_NOT_EXISTS;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.YUNFAN_DEVICE_IMEI_EXISTS;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.YUNFAN_DEVICE_NOT_EXISTS;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.YUNFAN_PRODUCT_TYPE_INVALID;

/**
 * 云帆 FDV6-W 设备 Admin 服务（05 §1.2，镜像维森 WeisensingDeviceService）。录入/维护走通用 iot_device 能力
 * （复用校验、initDevice；deviceType=0 直连设备不触发中物云注册设备快照通知），本层补云帆特有语义——
 * IMEI 唯一友好提示、external_device_id 身份、识别缓存联动；查询侧在线态直接派生自 device.state。
 *
 * <p>设备主档复用 iot_device（device_type=0 直连 + external_device_id=IMEI：私有 MQTT 协议直连 EMQX，
 * 非三方云中转，与中物云链路天然隔离，IOT-18）；IMEI 唯一性为应用层校验（uk_third_party_external 对
 * NULL connection 不生效）。与维森差异：①身份 IMEI 为 String（非数字 SC），invalidate 直接传字符串；
 * ②在线由 YunfanOnlineService 维护 device.state（Redis presence + 15min 超时），无进程内 TCP SessionRegistry，
 * 故 assemble 不联会话注册表；③FDV6-W 无 device_info 上报留存表，实时体征/跌倒经实时通道展示，列表不装配；
 * ④deviceName 可空缺省取 IMEI。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: IotDeviceService/IotDeviceMapper（通用设备域）、IotProductService/IotProductMapper（产品主档/集合过滤）、
 *               YunfanDeviceRegistry（IMEI 识别缓存失效）、YunfanThingModelSyncService（sync-model 联调委托）
 * idempotency: create 的 IMEI 查重后 createDevice 幂等；delete 重复调抛设备不存在；syncModel 委托幂等补齐
 * failure: 常规业务异常（错误码 1-050-016 段）
 * verification: YunfanDeviceServiceTest（全假依赖：IMEI 查重/产品门禁/两步身份写入/缓存失效/在线装配/sync 委托）；
 *              真实独立部署待验收（IOT-17）
 */
@Slf4j
@Service
@Validated
public class YunfanDeviceService {

    @Resource
    private IotDeviceMapper deviceMapper;
    @Resource
    private IotProductMapper productMapper;
    @Resource
    private IotDeviceService deviceService;
    @Resource
    private IotProductService productService;
    @Resource
    private YunfanDeviceRegistry deviceRegistry;
    @Resource
    private YunfanThingModelSyncService thingModelSyncService;

    /** 录入云帆设备（IMEI + 产品；「设备先上电、后台后录入」场景录入后即时恢复识别，05 §1.2）。 */
    public Long createYunfanDevice(YunfanDeviceCreateReqVO reqVO) {
        // IMEI 唯一（应用层；命中给友好提示而非 DB 冲突 500）
        if (deviceMapper.selectYunfanByImei(reqVO.getImei()) != null) {
            throw exception(YUNFAN_DEVICE_IMEI_EXISTS);
        }
        IotProductDO product = productService.getProduct(reqVO.getProductId());
        if (product == null) {
            throw exception(PRODUCT_NOT_EXISTS);
        }
        // 云帆门禁：deviceType=0 直连 + protocolType=yunfan（区别于标准三方 deviceType=3，IOT-18 隔离）
        if (!Objects.equals(product.getDeviceType(), IotProductDeviceTypeEnum.DIRECT.getType())
                || !YunfanThingModelSyncService.PROTOCOL_TYPE.equals(product.getProtocolType())) {
            throw exception(YUNFAN_PRODUCT_TYPE_INVALID);
        }
        // 复用通用设备创建：名称同产品唯一/分组/序列号校验 + initDevice（productKey/state/secret）；
        // deviceType=0 直连设备不触发 registeredDevicesChanged（中物云快照仅管三方设备）
        IotDeviceSaveReqVO saveReqVO = new IotDeviceSaveReqVO();
        // deviceName 缺省取 IMEI（IMEI 唯一 → 同产品内名称天然不撞）
        String deviceName = reqVO.getDeviceName();
        saveReqVO.setDeviceName(deviceName == null || deviceName.isBlank() ? reqVO.getImei() : deviceName);
        saveReqVO.setNickname(reqVO.getNickname());
        saveReqVO.setProductId(reqVO.getProductId());
        Long deviceId = deviceService.createDevice(saveReqVO);
        // 通用 VO 不含 externalDeviceId：补 IMEI 身份（MP 非 null 更新策略仅写该列，两步写入无中间可见态：
        // 识别门禁只认 IMEI → 该行在补 IMEI 前不会被 resolve 命中）
        IotDeviceDO patch = new IotDeviceDO();
        patch.setId(deviceId);
        patch.setExternalDeviceId(reqVO.getImei());
        deviceMapper.updateById(patch);
        // 失效负缓存/已知缓存：录入即时生效（「先上电后录入」恢复）
        deviceRegistry.invalidate(reqVO.getImei());
        log.info("[云帆设备录入] deviceId={} imei={} productId={}", deviceId, reqVO.getImei(), reqVO.getProductId());
        return deviceId;
    }

    /** 更新云帆设备（IMEI/产品/设备名为身份字段不可改；nickname/serialNumber 走通用 update）。 */
    public void updateYunfanDevice(YunfanDeviceUpdateReqVO reqVO) {
        IotDeviceDO device = validateYunfanDeviceExists(reqVO.getId());
        IotDeviceSaveReqVO saveReqVO = new IotDeviceSaveReqVO();
        saveReqVO.setId(reqVO.getId());
        saveReqVO.setNickname(reqVO.getNickname());
        saveReqVO.setSerialNumber(reqVO.getSerialNumber());
        deviceService.updateDevice(saveReqVO);
        deviceRegistry.invalidate(device.getExternalDeviceId());
    }

    public void deleteYunfanDevice(Long id) {
        IotDeviceDO device = validateYunfanDeviceExists(id);
        deviceService.deleteDevice(id);
        deviceRegistry.invalidate(device.getExternalDeviceId());
    }

    /** 分页（在线态派生自 device.state；产品集合过滤防混入维森/标准等其它直连厂商设备，05 §1.2）。 */
    public PageResult<YunfanDeviceRespVO> getYunfanDevicePage(YunfanDevicePageReqVO reqVO) {
        PageResult<IotDeviceDO> page = deviceMapper.selectYunfanPage(reqVO, yunfanProductIds());
        return new PageResult<>(assemble(page.getList()), page.getTotal());
    }

    /** 详情（非云帆设备返回 null，与通用 get 语义一致；直连 deviceType=0 且产品 protocolType=yunfan，
     * 维森/中控等其它直连厂商设备不返回——设备列表「维护」跳转的 get?id= 亦走此门禁）。 */
    public YunfanDeviceRespVO getYunfanDevice(Long id) {
        IotDeviceDO device = deviceMapper.selectById(id);
        if (device == null || !Objects.equals(device.getDeviceType(), IotProductDeviceTypeEnum.DIRECT.getType())) {
            return null;
        }
        if (!yunfanProductIds().contains(device.getProductId())) {
            return null;
        }
        return assemble(List.of(device)).get(0);
    }

    /**
     * sync-model 联调：委托云帆专属物模型同步服务（产品级，单模板 FALL_DETECTOR_FDV6W）。
     * 标准 IotThirdPartyProductSupport.syncTemplate 门禁 deviceType=3，云帆 deviceType=0 无法复用，
     * 故走自补 YunfanThingModelSyncService（其内校验 deviceType=0 + protocolType=yunfan，幂等补齐缺失物模型）。
     */
    public YunfanThingModelSyncService.SyncResult syncModel(Long productId) {
        return thingModelSyncService.syncTemplate(productId);
    }

    // ---------- 内部 ----------

    /** [IOT-DEPLOY] 云帆产品集合（protocolType=yunfan，产品数量级小按次查不缓存；
     * 分页/详情/改删门禁共用，避免云帆维护页混入/误删其它直连厂商设备）。 */
    private List<Long> yunfanProductIds() {
        List<IotProductDO> products = productMapper.selectListByProtocolType(YunfanThingModelSyncService.PROTOCOL_TYPE);
        if (products == null) { // 测试 mock 默认返回 null；空集合等价于无云帆产品，全部拦截
            return List.of();
        }
        return products.stream().map(IotProductDO::getId).toList();
    }

    private IotDeviceDO validateYunfanDeviceExists(Long id) {
        IotDeviceDO device = deviceMapper.selectById(id);
        if (device == null || !Objects.equals(device.getDeviceType(), IotProductDeviceTypeEnum.DIRECT.getType())
                || !yunfanProductIds().contains(device.getProductId())) {
            throw exception(YUNFAN_DEVICE_NOT_EXISTS);
        }
        return device;
    }

    /** 装配：iot_device → RespVO，imei 取 external_device_id，online 派生自 device.state（云帆在线落库，无会话注册表）。 */
    private List<YunfanDeviceRespVO> assemble(List<IotDeviceDO> devices) {
        if (devices.isEmpty()) {
            return List.of();
        }
        return devices.stream().map(device -> {
            YunfanDeviceRespVO respVO = BeanUtils.toBean(device, YunfanDeviceRespVO.class);
            respVO.setImei(device.getExternalDeviceId());
            respVO.setOnline(IotDeviceStateEnum.isOnline(device.getState()));
            return respVO;
        }).toList();
    }
}