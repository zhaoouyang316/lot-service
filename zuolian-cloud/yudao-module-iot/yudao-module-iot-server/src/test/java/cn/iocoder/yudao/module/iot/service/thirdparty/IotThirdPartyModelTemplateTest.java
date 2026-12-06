package cn.iocoder.yudao.module.iot.service.thirdparty;

import cn.iocoder.yudao.module.iot.core.thirdparty.*;
import cn.iocoder.yudao.module.iot.dal.dataobject.product.*;
import cn.iocoder.yudao.module.iot.dal.dataobject.thingmodel.IotThingModelDO;
import cn.iocoder.yudao.module.iot.dal.mysql.product.IotProductCategoryMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.product.IotProductMapper;
import cn.iocoder.yudao.module.iot.controller.admin.thingmodel.vo.IotThingModelSaveReqVO;
import cn.iocoder.yudao.module.iot.service.thingmodel.IotThingModelService;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class IotThirdPartyModelTemplateTest {
    IotThirdPartyProductSupport support;
    IotProductCategoryMapper categories;
    IotThingModelService models;
    @BeforeEach void init() {
        support=new IotThirdPartyProductSupport();categories=mock(IotProductCategoryMapper.class);models=mock(IotThingModelService.class);
        ReflectionTestUtils.setField(support,"categories",categories);ReflectionTestUtils.setField(support,"models",models);
        when(categories.selectById(17L)).thenReturn(new IotProductCategoryDO().setId(17L).setName("智能睡测仪").setStatus(0));
        when(categories.selectById(18L)).thenReturn(new IotProductCategoryDO().setId(18L).setName("健康评估垫").setStatus(0));
        when(models.getThingModelListByProductId(anyLong())).thenReturn(List.of());
    }
    IotProductDO product(long category,int type,int status) { return new IotProductDO().setId(30L).setProductKey("test").setCategoryId(category).setDeviceType(type).setStatus(status); }
    @Test void exactCategoryChoosesDifferentDefinitions() {
        assertThat(IotThirdPartyModelTemplateEnum.forCategory(" 健康评估垫 ").orElseThrow().identifiers()).hasSize(5).contains("heartRate","breathRate","bodyMontion","reportId","sourceTimestamp").doesNotContain("progress","vendorState","inBed");
        assertThat(IotThirdPartyModelTemplateEnum.forCategory("智能睡测仪").orElseThrow().identifiers()).containsExactlyInAnyOrder("heartRate","breathRate","bodyMontion","reportId","sourceTimestamp");
        assertThat(IotThirdPartyModelTemplateEnum.forCategory("其他分类")).isEmpty();
    }
    @Test void sleepCreatesOnlyFiveModelsBoundToProduct() {
        support.ensureModel(product(17,3,0));
        var captor=ArgumentCaptor.forClass(IotThingModelSaveReqVO.class);verify(models,times(5)).createThingModel(captor.capture());
        assertThat(captor.getAllValues()).allSatisfy(x->assertThat(x.getProductId()).isEqualTo(30L));
        assertThat(captor.getAllValues()).extracting(IotThingModelSaveReqVO::getIdentifier).doesNotContain("progress","vendorState","inBed");
    }
    @Test void padSyncsFiveModelsAndOrdinaryDeviceIsUntouched() {
        support.ensureModel(product(18,3,0));verify(models,times(5)).createThingModel(any());
        clearInvocations(models);support.ensureModel(product(18,0,0));verifyNoInteractions(models);
    }
    @Test void noFallbackForUnknownCategoryAndNoPublishedSchemaMutation() {
        assertThatThrownBy(()->support.ensureModel(product(999,3,0))).hasMessageContaining("有效且启用");
        assertThatThrownBy(()->support.ensureModel(product(17,3,1))).hasMessageContaining("已发布产品缺少");verify(models,never()).createThingModel(any());
    }
    @Test void collectorProjectionDoesNotLeakUnverifiedFieldsIntoEitherTemplate() {
        var input=new ZhongwuyunIotAdapter.Observation("DEV","R",1L,Map.of("heartRate",73.0,"bodyMontion",0.0,"progress",50.0,"inBed",true,"vendorState",4,"reportId","R","sourceTimestamp","1"));
        assertThat(IotThirdPartyModelTemplateEnum.SMART_SLEEP_MONITOR.project(input).orElseThrow().properties()).containsEntry("bodyMontion",0.0).doesNotContainKeys("progress","inBed","vendorState");
        assertThat(IotThirdPartyModelTemplateEnum.HEALTH_ASSESSMENT_PAD.project(input).orElseThrow().properties()).containsEntry("bodyMontion",0.0).doesNotContainKeys("progress","inBed","vendorState");
        var state=new ZhongwuyunIotAdapter.Observation("DEV","R",1L,Map.of("inBed",true,"vendorState",4,"reportId","R","sourceTimestamp","1"));
        assertThat(IotThirdPartyModelTemplateEnum.SMART_SLEEP_MONITOR.project(state)).isEmpty();
    }
    @Test void disabledCategoryDoesNotInterruptExistingProductCollection() {
        when(categories.selectById(17L)).thenReturn(new IotProductCategoryDO().setId(17L).setName("智能睡测仪").setStatus(1));
        assertThat(support.modelFor(product(17,3,1))).isEqualTo(IotThirdPartyModelTemplateEnum.SMART_SLEEP_MONITOR);
    }
    @Test void existingCompatibleModelIsNotDuplicated() {
        var definitions=IotThirdPartyModelTemplateEnum.SMART_SLEEP_MONITOR.definitions();
        var existing=new ArrayList<IotThingModelDO>();
        for(var def:definitions) existing.add(cn.iocoder.yudao.framework.common.util.json.JsonUtils.parseObject(cn.iocoder.yudao.framework.common.util.json.JsonUtils.toJsonString(def),IotThingModelDO.class));
        when(models.getThingModelListByProductId(30L)).thenReturn(existing);
        support.ensureModel(product(17,3,1));verify(models,never()).createThingModel(any());
    }

    /** 以下为新增：「同步物模型」手动选择模板的测试，上方原有测试方法未改。 */
    List<IotThingModelDO> sleepModels() {
        var list=new ArrayList<IotThingModelDO>();
        for(var def:IotThirdPartyModelTemplateEnum.SMART_SLEEP_MONITOR.definitions())
            list.add(cn.iocoder.yudao.framework.common.util.json.JsonUtils.parseObject(cn.iocoder.yudao.framework.common.util.json.JsonUtils.toJsonString(def),IotThingModelDO.class));
        return list;
    }
    IotProductMapper mockProducts(IotProductDO... products) {
        var mapper=mock(IotProductMapper.class);ReflectionTestUtils.setField(support,"products",mapper);
        for(var p:products) when(mapper.selectById(p.getId())).thenReturn(p);
        return mapper;
    }
    @Test void forKeyMatchesEnumNameOnly() {
        assertThat(IotThirdPartyModelTemplateEnum.forKey("SMART_SLEEP_MONITOR")).contains(IotThirdPartyModelTemplateEnum.SMART_SLEEP_MONITOR);
        assertThat(IotThirdPartyModelTemplateEnum.forKey(" HEALTH_ASSESSMENT_PAD ")).contains(IotThirdPartyModelTemplateEnum.HEALTH_ASSESSMENT_PAD);
        assertThat(IotThirdPartyModelTemplateEnum.forKey("智能睡测仪")).isEmpty();
        assertThat(IotThirdPartyModelTemplateEnum.forKey(null)).isEmpty();
        assertThat(IotThirdPartyModelTemplateEnum.forKey("NOT_EXISTS")).isEmpty();
    }
    @Test void explicitTemplateOverridesCategoryBinding() {
        // 分类 18 是「健康评估垫」，但产品显式选了睡测仪模板 → 以显式选择为准
        assertThat(support.modelFor(product(18,3,0).setThirdPartyModelTemplate("SMART_SLEEP_MONITOR")))
                .isEqualTo(IotThirdPartyModelTemplateEnum.SMART_SLEEP_MONITOR);
        // 分类 999 不存在（原先会抛「有效且启用」），显式选模板后不再受分类约束
        assertThat(support.modelFor(product(999,3,0).setThirdPartyModelTemplate("HEALTH_ASSESSMENT_PAD")))
                .isEqualTo(IotThirdPartyModelTemplateEnum.HEALTH_ASSESSMENT_PAD);
        // 未显式选择时仍回退分类名匹配，保证已有产品采集不中断
        assertThat(support.modelFor(product(18,3,0))).isEqualTo(IotThirdPartyModelTemplateEnum.HEALTH_ASSESSMENT_PAD);
    }
    @Test void syncTemplateRecordsKeyAndCreatesOnlyMissingModels() {
        var products=mockProducts(product(999,3,0));
        when(models.getThingModelListByProductId(30L)).thenReturn(List.of(),sleepModels());
        var result=support.syncTemplate(30L,"SMART_SLEEP_MONITOR");
        assertThat(result.templateKey()).isEqualTo("SMART_SLEEP_MONITOR");
        assertThat(result.templateName()).isEqualTo("智能睡测仪");
        assertThat(result.createdCount()).isEqualTo(5);
        assertThat(result.totalCount()).isEqualTo(5);
        verify(models,times(5)).createThingModel(any());
        var saved=ArgumentCaptor.forClass(IotProductDO.class);verify(products).updateById(saved.capture());
        assertThat(saved.getValue().getId()).isEqualTo(30L);
        assertThat(saved.getValue().getThirdPartyModelTemplate()).isEqualTo("SMART_SLEEP_MONITOR");
    }
    @Test void syncTemplateIsIdempotentWhenModelsAlreadyExist() {
        mockProducts(product(999,3,0));
        when(models.getThingModelListByProductId(30L)).thenReturn(sleepModels(),sleepModels());
        var result=support.syncTemplate(30L,"SMART_SLEEP_MONITOR");
        assertThat(result.createdCount()).isZero();
        assertThat(result.totalCount()).isEqualTo(5);
        verify(models,never()).createThingModel(any());
    }
    @Test void syncTemplateRejectsNonThirdPartyUnknownKeyAndMissingProduct() {
        mockProducts(product(17,0,0),product(17,3,0).setId(31L));
        assertThatThrownBy(()->support.syncTemplate(30L,"SMART_SLEEP_MONITOR")).hasMessageContaining("仅三方设备");
        assertThatThrownBy(()->support.syncTemplate(31L,"NOT_EXISTS")).hasMessageContaining("物模型模板不存在");
        assertThatThrownBy(()->support.syncTemplate(999L,"SMART_SLEEP_MONITOR")).hasMessageContaining("产品不存在");
        verifyNoInteractions(models);
    }
    @Test void anyCategoryProductCanSyncAnyTemplate() {
        // 分类 999 在枚举里没有任何匹配模板，但同步健康评估垫仍然成功 → 分类不再固定死物模型
        mockProducts(product(999,3,0));
        when(models.getThingModelListByProductId(30L)).thenReturn(List.of());
        var result=support.syncTemplate(30L,"HEALTH_ASSESSMENT_PAD");
        assertThat(result.createdCount()).isEqualTo(5);
        verify(models,times(5)).createThingModel(any());
    }

    /** 以下为新增：云帆 FDV6-W 模板（FALL_DETECTOR_FDV6W）结构测试。纯枚举校验，不经 support
     *  （云帆 deviceType=0 走独立 YunfanThingModelSyncService，不复用 deviceType=3 的 ensureModel）。上方原有测试方法未改。 */
    @Test void yunfanTemplateMatchesByKeyAndCategory() {
        assertThat(IotThirdPartyModelTemplateEnum.forKey("FALL_DETECTOR_FDV6W")).contains(IotThirdPartyModelTemplateEnum.FALL_DETECTOR_FDV6W);
        assertThat(IotThirdPartyModelTemplateEnum.forCategory("人体跌倒探测器")).contains(IotThirdPartyModelTemplateEnum.FALL_DETECTOR_FDV6W);
        assertThat(IotThirdPartyModelTemplateEnum.FALL_DETECTOR_FDV6W.version()).isEqualTo("fall-detector-fdv6w-v1");
    }
    @Test void yunfanIdentifiersCoverTemplateAndExcludeZhongwuyunFields() {
        var ids=IotThirdPartyModelTemplateEnum.FALL_DETECTOR_FDV6W.identifiers();
        assertThat(ids).hasSize(22)
                .contains("online","heartBeat","someoneExists","motionStatus","movementSigns","fallStatus","fallPosition","residentStatus","askForHelp",
                        "installHeight","humanSwitch","fallSwitch","fallHeightThreshold","fallDuration","residentWarningDuration","residentWarningDurationSwitch","sound_switch",
                        "initFinish","hardwareModel","firmwareVersionWiFi","firmwareVersion","firmwareVersionProduct")
                .doesNotContain("heartRate","breathRate","bodyMontion","reportId","sourceTimestamp");
    }
    @Test void yunfanAccessModeMonitoringReadOnlyConfigReadWrite() {
        var defs=IotThirdPartyModelTemplateEnum.FALL_DETECTOR_FDV6W.definitions();
        assertThat(accessModeOf(defs,"online")).isEqualTo("r");
        assertThat(accessModeOf(defs,"fallStatus")).isEqualTo("r");
        assertThat(accessModeOf(defs,"fallPosition")).isEqualTo("r");
        assertThat(accessModeOf(defs,"installHeight")).isEqualTo("rw");
        assertThat(accessModeOf(defs,"fallSwitch")).isEqualTo("rw");
        assertThat(accessModeOf(defs,"sound_switch")).isEqualTo("rw");
    }
    @Test void yunfanTemplateDoesNotAffectExistingTemplates() {
        // IOT-18 隔离：新增云帆模板不改既有中物云模板字段数
        assertThat(IotThirdPartyModelTemplateEnum.SMART_SLEEP_MONITOR.identifiers()).hasSize(5);
        assertThat(IotThirdPartyModelTemplateEnum.HEALTH_ASSESSMENT_PAD.identifiers()).hasSize(5);
    }
    @Test void yunfanDefinitionsDeserializeIntoThingModelSaveReqVO() {
        // 回归：每个云帆模板定义必须能反序列化为物模型创建 VO（struct/enum 列表型走 dataSpecsList）。
        // 同步路径 JsonUtils.parseObject 曾在 struct 误用 dataSpecs 时抛 MismatchedInputException，本测试钉住该契约。
        var defs = IotThirdPartyModelTemplateEnum.FALL_DETECTOR_FDV6W.definitions();
        assertThat(defs).hasSize(22);
        for (var def : defs) {
            var req = cn.iocoder.yudao.framework.common.util.json.JsonUtils.parseObject(
                    cn.iocoder.yudao.framework.common.util.json.JsonUtils.toJsonString(def), IotThingModelSaveReqVO.class);
            assertThat(req).isNotNull();
            assertThat(req.getIdentifier()).isEqualTo(def.get("identifier"));
            assertThat(req.getProperty()).isNotNull();
            assertThat(req.getProperty().getDataType()).isNotBlank();
        }
        // struct 成员规范必须落 dataSpecsList（列表型），而非 dataSpecs
        var fallPosition = defs.stream().filter(d -> "fallPosition".equals(d.get("identifier"))).findFirst().orElseThrow();
        var req = cn.iocoder.yudao.framework.common.util.json.JsonUtils.parseObject(
                cn.iocoder.yudao.framework.common.util.json.JsonUtils.toJsonString(fallPosition), IotThingModelSaveReqVO.class);
        assertThat(req.getProperty().getDataType()).isEqualTo("struct");
        assertThat(req.getProperty().getDataSpecsList()).hasSize(2);
        assertThat(req.getProperty().getDataSpecs()).isNull();
    }
    @SuppressWarnings("unchecked")
    private static String accessModeOf(List<Map<String,Object>> defs, String identifier) {
        return defs.stream().filter(d->identifier.equals(d.get("identifier"))).findFirst()
                .map(d->(String)((Map<String,Object>)d.get("property")).get("accessMode")).orElse(null);
    }
}
