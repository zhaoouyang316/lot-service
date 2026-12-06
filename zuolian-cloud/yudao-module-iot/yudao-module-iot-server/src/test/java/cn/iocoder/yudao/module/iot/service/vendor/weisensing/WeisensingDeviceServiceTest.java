package cn.iocoder.yudao.module.iot.service.vendor.weisensing;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.iot.controller.admin.device.vo.device.IotDeviceSaveReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.device.WeisensingDeviceCreateReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.device.WeisensingDevicePageReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.weisensing.vo.device.WeisensingDeviceRespVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.device.IotDeviceDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing.WeisensingDeviceInfoDO;
import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.product.IotProductMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.vendor.weisensing.WeisensingDeviceInfoMapper;
import cn.iocoder.yudao.module.iot.service.device.IotDeviceService;
import cn.iocoder.yudao.module.iot.service.product.IotProductService;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.server.WeisensingDeviceRegistry;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.server.WeisensingSessionRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Set;

import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.PRODUCT_NOT_EXISTS;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.WEISENSING_DEVICE_NOT_EXISTS;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.WEISENSING_DEVICE_SC_EXISTS;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.WEISENSING_PRODUCT_TYPE_INVALID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 维森设备 Admin 服务单测（§8.1）：SC 查重/产品类型校验/两步身份写入/缓存失效/在线装配。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone; verification=本类（全假依赖）
 */
class WeisensingDeviceServiceTest {

    private static final Long DEVICE_ID = 5L;
    private static final long SC = 1234567890L;
    private static final Long PRODUCT_ID = 88L;

    private IotDeviceMapper deviceMapper;
    private WeisensingDeviceInfoMapper deviceInfoMapper;
    private IotProductMapper productMapper;
    private IotDeviceService deviceService;
    private IotProductService productService;
    private WeisensingDeviceRegistry deviceRegistry;
    private WeisensingSessionRegistry sessionRegistry;
    private WeisensingDeviceService service;

    @BeforeEach
    void setUp() {
        deviceMapper = Mockito.mock(IotDeviceMapper.class);
        deviceInfoMapper = Mockito.mock(WeisensingDeviceInfoMapper.class);
        productMapper = Mockito.mock(IotProductMapper.class);
        deviceService = Mockito.mock(IotDeviceService.class);
        productService = Mockito.mock(IotProductService.class);
        deviceRegistry = Mockito.mock(WeisensingDeviceRegistry.class);
        sessionRegistry = Mockito.mock(WeisensingSessionRegistry.class);
        service = new WeisensingDeviceService();
        ReflectionTestUtils.setField(service, "deviceMapper", deviceMapper);
        ReflectionTestUtils.setField(service, "deviceInfoMapper", deviceInfoMapper);
        ReflectionTestUtils.setField(service, "productMapper", productMapper);
        ReflectionTestUtils.setField(service, "deviceService", deviceService);
        ReflectionTestUtils.setField(service, "productService", productService);
        ReflectionTestUtils.setField(service, "deviceRegistry", deviceRegistry);
        ReflectionTestUtils.setField(service, "sessionRegistry", sessionRegistry);
    }

    private static WeisensingDeviceCreateReqVO createReq() {
        WeisensingDeviceCreateReqVO reqVO = new WeisensingDeviceCreateReqVO();
        reqVO.setSc(String.valueOf(SC));
        reqVO.setDeviceName("张奶奶床位雷达");
        reqVO.setNickname("302 房间");
        reqVO.setProductId(PRODUCT_ID);
        return reqVO;
    }

    private static IotProductDO product(Integer deviceType) {
        return IotProductDO.builder().id(PRODUCT_ID).deviceType(deviceType).build();
    }

    private static IotDeviceDO weisensingDevice(Long id, String sc) {
        return IotDeviceDO.builder().id(id).deviceType(0).externalDeviceId(sc)
                .deviceName("床-" + id).productId(PRODUCT_ID).build();
    }

    /** 模拟库里的维森产品集合（产品过滤门禁的数据源）。 */
    private void stubWeisensingProducts() {
        when(productMapper.selectListByProtocolType(any(String.class)))
                .thenReturn(List.of(product(0)));
    }

    // ---------- create ----------

    @Test
    void createScDuplicateThrowsFriendlyError() {
        when(deviceMapper.selectWeisensingBySc(String.valueOf(SC)))
                .thenReturn(weisensingDevice(9L, String.valueOf(SC)));

        assertThatThrownBy(() -> service.createWeisensingDevice(createReq()))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(WEISENSING_DEVICE_SC_EXISTS.getCode()));
        verifyNoInteractions(productService, deviceService);
    }

    @Test
    void createProductMissingThrows() {
        when(productService.getProduct(PRODUCT_ID)).thenReturn(null);

        assertThatThrownBy(() -> service.createWeisensingDevice(createReq()))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(PRODUCT_NOT_EXISTS.getCode()));
        verifyNoInteractions(deviceService);
    }

    @Test
    void createProductTypeInvalidThrows() {
        // 三方设备(3)产品也不允许录维森：维森是直连设备(0)，三方语义属中物云链路
        when(productService.getProduct(PRODUCT_ID)).thenReturn(product(3));

        assertThatThrownBy(() -> service.createWeisensingDevice(createReq()))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(WEISENSING_PRODUCT_TYPE_INVALID.getCode()));
        verifyNoInteractions(deviceService);
    }

    @Test
    void createSuccessTwoStepIdentityWriteAndInvalidatesGraceCache() {
        when(productService.getProduct(PRODUCT_ID)).thenReturn(product(0));
        when(deviceService.createDevice(any(IotDeviceSaveReqVO.class))).thenReturn(8L);

        Long deviceId = service.createWeisensingDevice(createReq());

        assertThat(deviceId).isEqualTo(8L);
        // 第一步：通用创建（名称/昵称/产品透传）
        ArgumentCaptor<IotDeviceSaveReqVO> saveCaptor = ArgumentCaptor.forClass(IotDeviceSaveReqVO.class);
        verify(deviceService).createDevice(saveCaptor.capture());
        assertThat(saveCaptor.getValue().getDeviceName()).isEqualTo("张奶奶床位雷达");
        assertThat(saveCaptor.getValue().getNickname()).isEqualTo("302 房间");
        assertThat(saveCaptor.getValue().getProductId()).isEqualTo(PRODUCT_ID);
        // 第二步：补 SC 身份（MP 非 null 更新策略仅写 external_device_id 列）
        ArgumentCaptor<IotDeviceDO> patchCaptor = ArgumentCaptor.forClass(IotDeviceDO.class);
        verify(deviceMapper).updateById(patchCaptor.capture());
        assertThat(patchCaptor.getValue().getId()).isEqualTo(8L);
        assertThat(patchCaptor.getValue().getExternalDeviceId()).isEqualTo(String.valueOf(SC));
        // 录入即时失效宽限期缓存（§12-Q7）
        verify(deviceRegistry).invalidate(SC);
    }

    // ---------- delete ----------

    @Test
    void deleteNotWeisensingThrows() {
        when(deviceMapper.selectById(DEVICE_ID))
                .thenReturn(IotDeviceDO.builder().id(DEVICE_ID).deviceType(1).build());

        assertThatThrownBy(() -> service.deleteWeisensingDevice(DEVICE_ID))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(WEISENSING_DEVICE_NOT_EXISTS.getCode()));
        verify(deviceService, never()).deleteDevice(any());
    }

    @Test
    void deleteSuccessInvalidatesRegistry() {
        stubWeisensingProducts();
        when(deviceMapper.selectById(DEVICE_ID)).thenReturn(weisensingDevice(DEVICE_ID, String.valueOf(SC)));

        service.deleteWeisensingDevice(DEVICE_ID);

        verify(deviceService).deleteDevice(DEVICE_ID);
        verify(deviceRegistry).invalidate(SC);
    }

    @Test
    void deleteDirectDeviceOfOtherVendorThrows() {
        // 直连(0)但非维森产品（如中控/云帆）：改删门禁拦截，防止维森维护页误删其它厂商设备
        when(deviceMapper.selectById(DEVICE_ID)).thenReturn(IotDeviceDO.builder()
                .id(DEVICE_ID).deviceType(0).productId(999L).build());

        assertThatThrownBy(() -> service.deleteWeisensingDevice(DEVICE_ID))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(WEISENSING_DEVICE_NOT_EXISTS.getCode()));
        verify(deviceService, never()).deleteDevice(any());
    }

    // ---------- 查询装配 ----------

    @Test
    void pageAssemblesOnlineFlagAndReportedInfo() {
        stubWeisensingProducts();
        IotDeviceDO online = weisensingDevice(5L, String.valueOf(SC));
        IotDeviceDO offline = weisensingDevice(6L, "9876543210");
        when(deviceMapper.selectWeisensingPage(any(WeisensingDevicePageReqVO.class), anyCollection()))
                .thenReturn(new PageResult<>(List.of(online, offline), 2L));
        when(sessionRegistry.onlineScs()).thenReturn(Set.of(SC));
        when(deviceInfoMapper.selectListByDeviceIds(anyCollection())).thenReturn(List.of(
                WeisensingDeviceInfoDO.builder().deviceId(5L).appVersion(0x2663)
                        .networkType(0).wifiSsid("HOME").serverAddress("example.invalid")
                        .serverPort(48092).build()));

        PageResult<WeisensingDeviceRespVO> page = service.getWeisensingDevicePage(new WeisensingDevicePageReqVO());

        assertThat(page.getTotal()).isEqualTo(2);
        assertThat(page.getList()).hasSize(2);
        WeisensingDeviceRespVO onlineVo = page.getList().get(0);
        assertThat(onlineVo.getId()).isEqualTo(5L);
        assertThat(onlineVo.getScCode()).isEqualTo(String.valueOf(SC));
        assertThat(onlineVo.getOnline()).isTrue();
        assertThat(onlineVo.getAppVersion()).isEqualTo(0x2663);
        assertThat(onlineVo.getAppVersionText()).isNotBlank(); // formatVersion 展示
        assertThat(onlineVo.getWifiSsid()).isEqualTo("HOME");
        assertThat(onlineVo.getServerPort()).isEqualTo(48092);
        WeisensingDeviceRespVO offlineVo = page.getList().get(1);
        assertThat(offlineVo.getOnline()).isFalse();
        assertThat(offlineVo.getAppVersion()).isNull(); // 无上报留存
    }

    @Test
    void getOnlineDevicesEmptySkipsLookup() {
        when(sessionRegistry.onlineScs()).thenReturn(Set.of());

        assertThat(service.getOnlineDevices()).isEmpty();
        verifyNoInteractions(deviceMapper);
    }

    @Test
    void getOnlineDevicesResolvesByScs() {
        stubWeisensingProducts();
        when(sessionRegistry.onlineScs()).thenReturn(Set.of(SC));
        when(deviceMapper.selectListWeisensingByScs(anyCollection(), anyCollection()))
                .thenReturn(List.of(weisensingDevice(DEVICE_ID, String.valueOf(SC))));
        when(deviceInfoMapper.selectListByDeviceIds(anyCollection())).thenReturn(List.of());

        List<WeisensingDeviceRespVO> devices = service.getOnlineDevices();

        assertThat(devices).hasSize(1);
        assertThat(devices.get(0).getId()).isEqualTo(DEVICE_ID);
        assertThat(devices.get(0).getOnline()).isTrue();
        verify(deviceMapper).selectListWeisensingByScs(eq(List.of(String.valueOf(SC))), anyCollection());
    }

    @Test
    void getDirectDeviceOfOtherVendorReturnsNull() {
        // 直连(0)但非维森产品（如中控扶手屏）：详情不返回，维护页跳转 get?id= 不命中
        when(deviceMapper.selectById(DEVICE_ID)).thenReturn(IotDeviceDO.builder()
                .id(DEVICE_ID).deviceType(0).productId(999L).build());

        assertThat(service.getWeisensingDevice(DEVICE_ID)).isNull();
    }

    @Test
    void getNotWeisensingReturnsNull() {
        when(deviceMapper.selectById(DEVICE_ID))
                .thenReturn(IotDeviceDO.builder().id(DEVICE_ID).deviceType(2).build());

        assertThat(service.getWeisensingDevice(DEVICE_ID)).isNull();
    }

    @Test
    void getWeisensingDeviceAssembles() {
        stubWeisensingProducts();
        when(deviceMapper.selectById(DEVICE_ID)).thenReturn(weisensingDevice(DEVICE_ID, String.valueOf(SC)));
        when(sessionRegistry.onlineScs()).thenReturn(Set.of());
        when(deviceInfoMapper.selectListByDeviceIds(anyCollection())).thenReturn(List.of());

        WeisensingDeviceRespVO respVO = service.getWeisensingDevice(DEVICE_ID);

        assertThat(respVO).isNotNull();
        assertThat(respVO.getId()).isEqualTo(DEVICE_ID);
        assertThat(respVO.getScCode()).isEqualTo(String.valueOf(SC));
        assertThat(respVO.getOnline()).isFalse();
    }
}
