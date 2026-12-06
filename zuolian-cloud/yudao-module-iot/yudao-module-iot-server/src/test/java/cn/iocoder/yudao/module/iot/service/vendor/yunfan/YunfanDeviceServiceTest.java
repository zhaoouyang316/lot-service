package cn.iocoder.yudao.module.iot.service.vendor.yunfan;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.iot.controller.admin.device.vo.device.IotDeviceSaveReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.device.YunfanDeviceCreateReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.device.YunfanDevicePageReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.device.YunfanDeviceRespVO;
import cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.device.YunfanDeviceUpdateReqVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO;
import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.product.IotProductMapper;
import cn.iocoder.yudao.module.iot.service.device.IotDeviceService;
import cn.iocoder.yudao.module.iot.service.product.IotProductService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.PRODUCT_NOT_EXISTS;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.YUNFAN_DEVICE_IMEI_EXISTS;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.YUNFAN_DEVICE_NOT_EXISTS;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.YUNFAN_PRODUCT_TYPE_INVALID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 云帆设备 Admin 服务单测（05 §1.2，镜像 WeisensingDeviceServiceTest）：IMEI 查重/产品门禁（deviceType=0 +
 * protocolType=yunfan）/两步身份写入/缓存失效/在线态派生自 device.state/sync-model 委托。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone; verification=本类（全假依赖）
 */
class YunfanDeviceServiceTest {

    private static final Long DEVICE_ID = 5L;
    private static final String IMEI = "860000000000001";
    private static final Long PRODUCT_ID = 88L;

    private IotDeviceMapper deviceMapper;
    private IotProductMapper productMapper;
    private IotDeviceService deviceService;
    private IotProductService productService;
    private YunfanDeviceRegistry deviceRegistry;
    private YunfanThingModelSyncService thingModelSyncService;
    private YunfanDeviceService service;

    @BeforeEach
    void setUp() {
        deviceMapper = Mockito.mock(IotDeviceMapper.class);
        productMapper = Mockito.mock(IotProductMapper.class);
        deviceService = Mockito.mock(IotDeviceService.class);
        productService = Mockito.mock(IotProductService.class);
        deviceRegistry = Mockito.mock(YunfanDeviceRegistry.class);
        thingModelSyncService = Mockito.mock(YunfanThingModelSyncService.class);
        service = new YunfanDeviceService();
        ReflectionTestUtils.setField(service, "deviceMapper", deviceMapper);
        ReflectionTestUtils.setField(service, "productMapper", productMapper);
        ReflectionTestUtils.setField(service, "deviceService", deviceService);
        ReflectionTestUtils.setField(service, "productService", productService);
        ReflectionTestUtils.setField(service, "deviceRegistry", deviceRegistry);
        ReflectionTestUtils.setField(service, "thingModelSyncService", thingModelSyncService);
    }

    private static YunfanDeviceCreateReqVO createReq() {
        YunfanDeviceCreateReqVO reqVO = new YunfanDeviceCreateReqVO();
        reqVO.setImei(IMEI);
        reqVO.setDeviceName("张爷爷跌倒探测器");
        reqVO.setNickname("302 房间");
        reqVO.setProductId(PRODUCT_ID);
        return reqVO;
    }

    private static IotProductDO product(Integer deviceType, String protocolType) {
        return IotProductDO.builder().id(PRODUCT_ID).deviceType(deviceType).protocolType(protocolType).build();
    }

    private static IotDeviceDO yunfanDevice(Long id, String imei, Integer state) {
        return IotDeviceDO.builder().id(id).deviceType(0).externalDeviceId(imei)
                .deviceName("设备-" + id).productId(PRODUCT_ID).state(state).build();
    }

    /** 模拟库里的云帆产品集合（产品过滤门禁的数据源）。 */
    private void stubYunfanProducts() {
        when(productMapper.selectListByProtocolType(any(String.class)))
                .thenReturn(List.of(product(0, "yunfan")));
    }

    // ---------- create ----------

    @Test
    void createImeiDuplicateThrowsFriendlyError() {
        when(deviceMapper.selectYunfanByImei(IMEI)).thenReturn(yunfanDevice(9L, IMEI, 1));

        assertThatThrownBy(() -> service.createYunfanDevice(createReq()))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(YUNFAN_DEVICE_IMEI_EXISTS.getCode()));
        verifyNoInteractions(productService, deviceService);
    }

    @Test
    void createProductMissingThrows() {
        when(productService.getProduct(PRODUCT_ID)).thenReturn(null);

        assertThatThrownBy(() -> service.createYunfanDevice(createReq()))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(PRODUCT_NOT_EXISTS.getCode()));
        verifyNoInteractions(deviceService);
    }

    @Test
    void createThirdPartyProductTypeThrows() {
        // 三方云中转设备(3)不允许录云帆：云帆是直连设备(0)，三方语义属中物云链路（IOT-18）
        when(productService.getProduct(PRODUCT_ID)).thenReturn(product(3, "yunfan"));

        assertThatThrownBy(() -> service.createYunfanDevice(createReq()))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(YUNFAN_PRODUCT_TYPE_INVALID.getCode()));
        verifyNoInteractions(deviceService);
    }

    @Test
    void createDirectButNonYunfanProtocolThrows() {
        // 直连(0)但协议非 yunfan（如维森/标准 MQTT）：云帆门禁拦截，防混入其它直连厂商
        when(productService.getProduct(PRODUCT_ID)).thenReturn(product(0, "mqtt"));

        assertThatThrownBy(() -> service.createYunfanDevice(createReq()))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(YUNFAN_PRODUCT_TYPE_INVALID.getCode()));
        verifyNoInteractions(deviceService);
    }

    @Test
    void createSuccessTwoStepIdentityWriteAndInvalidatesCache() {
        when(productService.getProduct(PRODUCT_ID)).thenReturn(product(0, "yunfan"));
        when(deviceService.createDevice(any(IotDeviceSaveReqVO.class))).thenReturn(8L);

        Long deviceId = service.createYunfanDevice(createReq());

        assertThat(deviceId).isEqualTo(8L);
        // 第一步：通用创建（名称/昵称/产品透传）
        ArgumentCaptor<IotDeviceSaveReqVO> saveCaptor = ArgumentCaptor.forClass(IotDeviceSaveReqVO.class);
        verify(deviceService).createDevice(saveCaptor.capture());
        assertThat(saveCaptor.getValue().getDeviceName()).isEqualTo("张爷爷跌倒探测器");
        assertThat(saveCaptor.getValue().getNickname()).isEqualTo("302 房间");
        assertThat(saveCaptor.getValue().getProductId()).isEqualTo(PRODUCT_ID);
        // 第二步：补 IMEI 身份（MP 非 null 更新策略仅写 external_device_id 列）
        ArgumentCaptor<IotDeviceDO> patchCaptor = ArgumentCaptor.forClass(IotDeviceDO.class);
        verify(deviceMapper).updateById(patchCaptor.capture());
        assertThat(patchCaptor.getValue().getId()).isEqualTo(8L);
        assertThat(patchCaptor.getValue().getExternalDeviceId()).isEqualTo(IMEI);
        // 录入即时失效识别缓存（「先上电后录入」恢复）
        verify(deviceRegistry).invalidate(IMEI);
    }

    @Test
    void createDefaultsDeviceNameToImei() {
        when(productService.getProduct(PRODUCT_ID)).thenReturn(product(0, "yunfan"));
        when(deviceService.createDevice(any(IotDeviceSaveReqVO.class))).thenReturn(8L);
        YunfanDeviceCreateReqVO reqVO = createReq();
        reqVO.setDeviceName("   "); // 空白 → 缺省取 IMEI

        service.createYunfanDevice(reqVO);

        ArgumentCaptor<IotDeviceSaveReqVO> captor = ArgumentCaptor.forClass(IotDeviceSaveReqVO.class);
        verify(deviceService).createDevice(captor.capture());
        assertThat(captor.getValue().getDeviceName()).isEqualTo(IMEI);
    }

    // ---------- update ----------

    @Test
    void updateSuccessInvalidatesRegistry() {
        stubYunfanProducts();
        when(deviceMapper.selectById(DEVICE_ID)).thenReturn(yunfanDevice(DEVICE_ID, IMEI, 1));
        YunfanDeviceUpdateReqVO reqVO = new YunfanDeviceUpdateReqVO();
        reqVO.setId(DEVICE_ID);
        reqVO.setNickname("303 房间");
        reqVO.setSerialNumber("SN-001");

        service.updateYunfanDevice(reqVO);

        ArgumentCaptor<IotDeviceSaveReqVO> captor = ArgumentCaptor.forClass(IotDeviceSaveReqVO.class);
        verify(deviceService).updateDevice(captor.capture());
        assertThat(captor.getValue().getId()).isEqualTo(DEVICE_ID);
        assertThat(captor.getValue().getNickname()).isEqualTo("303 房间");
        assertThat(captor.getValue().getSerialNumber()).isEqualTo("SN-001");
        verify(deviceRegistry).invalidate(IMEI);
    }

    @Test
    void updateNotYunfanThrows() {
        when(deviceMapper.selectById(DEVICE_ID)).thenReturn(IotDeviceDO.builder().id(DEVICE_ID).deviceType(2).build());
        YunfanDeviceUpdateReqVO reqVO = new YunfanDeviceUpdateReqVO();
        reqVO.setId(DEVICE_ID);

        assertThatThrownBy(() -> service.updateYunfanDevice(reqVO))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(YUNFAN_DEVICE_NOT_EXISTS.getCode()));
        verify(deviceService, never()).updateDevice(any(IotDeviceSaveReqVO.class));
    }

    // ---------- delete ----------

    @Test
    void deleteNotYunfanThrows() {
        when(deviceMapper.selectById(DEVICE_ID)).thenReturn(IotDeviceDO.builder().id(DEVICE_ID).deviceType(1).build());

        assertThatThrownBy(() -> service.deleteYunfanDevice(DEVICE_ID))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(YUNFAN_DEVICE_NOT_EXISTS.getCode()));
        verify(deviceService, never()).deleteDevice(any());
    }

    @Test
    void deleteSuccessInvalidatesRegistry() {
        stubYunfanProducts();
        when(deviceMapper.selectById(DEVICE_ID)).thenReturn(yunfanDevice(DEVICE_ID, IMEI, 1));

        service.deleteYunfanDevice(DEVICE_ID);

        verify(deviceService).deleteDevice(DEVICE_ID);
        verify(deviceRegistry).invalidate(IMEI);
    }

    @Test
    void deleteDirectDeviceOfOtherVendorThrows() {
        // 直连(0)但非云帆产品（如维森/中控）：改删门禁拦截，防止云帆维护页误删其它厂商设备
        when(deviceMapper.selectById(DEVICE_ID)).thenReturn(IotDeviceDO.builder()
                .id(DEVICE_ID).deviceType(0).productId(999L).build());

        assertThatThrownBy(() -> service.deleteYunfanDevice(DEVICE_ID))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(YUNFAN_DEVICE_NOT_EXISTS.getCode()));
        verify(deviceService, never()).deleteDevice(any());
    }

    // ---------- 查询装配（在线态派生自 device.state） ----------

    @Test
    void pageAssemblesOnlineFlagFromState() {
        stubYunfanProducts();
        IotDeviceDO online = yunfanDevice(5L, IMEI, 1);
        IotDeviceDO offline = yunfanDevice(6L, "860000000000002", 2);
        IotDeviceDO inactive = yunfanDevice(7L, "860000000000003", 0);
        when(deviceMapper.selectYunfanPage(any(YunfanDevicePageReqVO.class), anyCollection()))
                .thenReturn(new PageResult<>(List.of(online, offline, inactive), 3L));

        PageResult<YunfanDeviceRespVO> page = service.getYunfanDevicePage(new YunfanDevicePageReqVO());

        assertThat(page.getTotal()).isEqualTo(3);
        assertThat(page.getList()).hasSize(3);
        YunfanDeviceRespVO onlineVo = page.getList().get(0);
        assertThat(onlineVo.getId()).isEqualTo(5L);
        assertThat(onlineVo.getImei()).isEqualTo(IMEI);
        assertThat(onlineVo.getOnline()).isTrue();
        assertThat(page.getList().get(1).getOnline()).isFalse(); // OFFLINE
        assertThat(page.getList().get(2).getOnline()).isFalse(); // INACTIVE 非在线
    }

    @Test
    void getDirectDeviceOfOtherVendorReturnsNull() {
        // 直连(0)但非云帆产品（如中控扶手屏）：详情不返回，维护页跳转 get?id= 不命中
        when(deviceMapper.selectById(DEVICE_ID)).thenReturn(IotDeviceDO.builder()
                .id(DEVICE_ID).deviceType(0).productId(999L).build());

        assertThat(service.getYunfanDevice(DEVICE_ID)).isNull();
    }

    @Test
    void getNotYunfanReturnsNull() {
        when(deviceMapper.selectById(DEVICE_ID)).thenReturn(IotDeviceDO.builder().id(DEVICE_ID).deviceType(2).build());

        assertThat(service.getYunfanDevice(DEVICE_ID)).isNull();
    }

    @Test
    void getYunfanDeviceAssembles() {
        stubYunfanProducts();
        when(deviceMapper.selectById(DEVICE_ID)).thenReturn(yunfanDevice(DEVICE_ID, IMEI, 1));

        YunfanDeviceRespVO respVO = service.getYunfanDevice(DEVICE_ID);

        assertThat(respVO).isNotNull();
        assertThat(respVO.getId()).isEqualTo(DEVICE_ID);
        assertThat(respVO.getImei()).isEqualTo(IMEI);
        assertThat(respVO.getOnline()).isTrue();
    }

    // ---------- sync-model 联调 ----------

    @Test
    void syncModelDelegatesToSyncService() {
        YunfanThingModelSyncService.SyncResult result =
                new YunfanThingModelSyncService.SyncResult("FALL_DETECTOR_FDV6W", "跌倒探测器", 8, 8);
        when(thingModelSyncService.syncTemplate(PRODUCT_ID)).thenReturn(result);

        assertThat(service.syncModel(PRODUCT_ID)).isSameAs(result);
        verify(thingModelSyncService).syncTemplate(PRODUCT_ID);
    }
}