package cn.iocoder.yudao.module.iot.service.vendor.yunfan;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.module.iot.controller.admin.thingmodel.vo.IotThingModelSaveReqVO;
import cn.iocoder.yudao.module.iot.core.thirdparty.IotThirdPartyModelTemplateEnum;
import cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.thingmodel.IotThingModelDO;
import cn.iocoder.yudao.module.iot.dal.mysql.product.IotProductMapper;
import cn.iocoder.yudao.module.iot.service.thingmodel.IotThingModelService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;

import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.PRODUCT_NOT_EXISTS;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.YUNFAN_TEMPLATE_SYNC_INVALID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 云帆物模型同步服务单测（02 §1 / 05 §3.2）：类型门禁（deviceType=0 + protocolType=yunfan）/落库模板/幂等补齐。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone; verification=本类（全假依赖，无 Spring 上下文）
 */
class YunfanThingModelSyncServiceTest {

    private static final Long PRODUCT_ID = 88L;
    private static final IotThirdPartyModelTemplateEnum TEMPLATE = IotThirdPartyModelTemplateEnum.FALL_DETECTOR_FDV6W;

    private IotProductMapper products;
    private IotThingModelService models;
    private YunfanThingModelSyncService service;

    @BeforeEach
    void setUp() {
        products = Mockito.mock(IotProductMapper.class);
        models = Mockito.mock(IotThingModelService.class);
        service = new YunfanThingModelSyncService();
        ReflectionTestUtils.setField(service, "products", products);
        ReflectionTestUtils.setField(service, "models", models);
    }

    private static IotProductDO yunfanProduct() {
        return IotProductDO.builder().id(PRODUCT_ID).deviceType(0).protocolType("yunfan")
                .productKey("pk-yunfan").status(0).build();
    }

    private static List<IotThingModelDO> modelsOf(String... identifiers) {
        List<IotThingModelDO> list = new ArrayList<>();
        for (String id : identifiers) {
            list.add(IotThingModelDO.builder().identifier(id).build());
        }
        return list;
    }

    @Test
    void syncProductMissingThrows() {
        when(products.selectById(PRODUCT_ID)).thenReturn(null);

        assertThatThrownBy(() -> service.syncTemplate(PRODUCT_ID))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(PRODUCT_NOT_EXISTS.getCode()));
        verifyNoInteractions(models);
    }

    @Test
    void syncNotDirectTypeThrows() {
        // 三方设备(3)产品不允许走云帆同步：云帆是直连设备(0)
        when(products.selectById(PRODUCT_ID)).thenReturn(
                IotProductDO.builder().id(PRODUCT_ID).deviceType(3).protocolType("yunfan").build());

        assertThatThrownBy(() -> service.syncTemplate(PRODUCT_ID))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(YUNFAN_TEMPLATE_SYNC_INVALID.getCode()));
        verify(products, never()).updateById(any(IotProductDO.class));
        verifyNoInteractions(models);
    }

    @Test
    void syncNotYunfanProtocolThrows() {
        // 直连设备(0)但协议非 yunfan（如维森 tcp / 标准 mqtt）不允许走云帆同步
        when(products.selectById(PRODUCT_ID)).thenReturn(
                IotProductDO.builder().id(PRODUCT_ID).deviceType(0).protocolType("mqtt").build());

        assertThatThrownBy(() -> service.syncTemplate(PRODUCT_ID))
                .isInstanceOfSatisfying(ServiceException.class, e ->
                        assertThat(e.getCode()).isEqualTo(YUNFAN_TEMPLATE_SYNC_INVALID.getCode()));
        verify(products, never()).updateById(any(IotProductDO.class));
        verifyNoInteractions(models);
    }

    @Test
    void syncSuccessPersistsTemplateAndFillsAll() {
        when(products.selectById(PRODUCT_ID)).thenReturn(yunfanProduct());
        when(models.getThingModelListByProductId(PRODUCT_ID)).thenReturn(List.of());

        YunfanThingModelSyncService.SyncResult result = service.syncTemplate(PRODUCT_ID);

        assertThat(result.templateKey()).isEqualTo(TEMPLATE.name());
        assertThat(result.templateName()).isEqualTo(TEMPLATE.categoryName());
        // 物模型按上报字段集创建（监测 9 字段），不是模板全量 22
        assertThat(result.createdCount()).isEqualTo(TEMPLATE.reportDefinitions().size());
        assertThat(TEMPLATE.reportDefinitions().size()).isEqualTo(9);
        // 落库模板标识（updateById 仅写该列）
        ArgumentCaptor<IotProductDO> captor = ArgumentCaptor.forClass(IotProductDO.class);
        verify(products).updateById(captor.capture());
        assertThat(captor.getValue().getId()).isEqualTo(PRODUCT_ID);
        assertThat(captor.getValue().getThirdPartyModelTemplate()).isEqualTo(TEMPLATE.name());
        // 每个上报字段创建一次，且透传 productId/productKey
        ArgumentCaptor<IotThingModelSaveReqVO> reqCaptor = ArgumentCaptor.forClass(IotThingModelSaveReqVO.class);
        verify(models, times(TEMPLATE.reportDefinitions().size())).createThingModel(reqCaptor.capture());
        assertThat(reqCaptor.getAllValues()).allSatisfy(req -> {
            assertThat(req.getProductId()).isEqualTo(PRODUCT_ID);
            assertThat(req.getProductKey()).isEqualTo("pk-yunfan");
        });
        // 配置/信息字段不进物模型（不入 TD；get/set 校验仍用模板全量 identifiers）
        var createdIds = reqCaptor.getAllValues().stream().map(IotThingModelSaveReqVO::getIdentifier).toList();
        assertThat(createdIds).containsExactlyInAnyOrder(
                "online", "heartBeat", "someoneExists", "motionStatus", "movementSigns",
                "fallStatus", "fallPosition", "residentStatus", "askForHelp");
        assertThat(createdIds).doesNotContain("installHeight", "fallSwitch", "hardwareModel");
    }

    @Test
    void syncIdempotentSkipsAllExisting() {
        when(products.selectById(PRODUCT_ID)).thenReturn(yunfanProduct());
        List<IotThingModelDO> all = new ArrayList<>();
        TEMPLATE.definitions().forEach(def ->
                all.add(IotThingModelDO.builder().identifier((String) def.get("identifier")).build()));
        when(models.getThingModelListByProductId(PRODUCT_ID)).thenReturn(all);

        YunfanThingModelSyncService.SyncResult result = service.syncTemplate(PRODUCT_ID);

        assertThat(result.createdCount()).isZero();
        verify(models, never()).createThingModel(any());
        // 仍落库模板标识（重复同步幂等）
        verify(products).updateById(any(IotProductDO.class));
    }

    @Test
    void syncPartialExistingFillsOnlyMissing() {
        when(products.selectById(PRODUCT_ID)).thenReturn(yunfanProduct());
        when(models.getThingModelListByProductId(PRODUCT_ID)).thenReturn(modelsOf("online", "fallStatus"));

        YunfanThingModelSyncService.SyncResult result = service.syncTemplate(PRODUCT_ID);

        assertThat(result.createdCount()).isEqualTo(TEMPLATE.reportDefinitions().size() - 2);
        verify(models, times(TEMPLATE.reportDefinitions().size() - 2)).createThingModel(any(IotThingModelSaveReqVO.class));
    }
}