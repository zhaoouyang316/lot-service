package cn.iocoder.yudao.module.iot.service.vendor.yunfan;

import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.iot.controller.admin.thingmodel.vo.IotThingModelSaveReqVO;
import cn.iocoder.yudao.module.iot.core.thirdparty.IotThirdPartyModelTemplateEnum;
import cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO;
import cn.iocoder.yudao.module.iot.dal.dataobject.thingmodel.IotThingModelDO;
import cn.iocoder.yudao.module.iot.dal.mysql.product.IotProductMapper;
import cn.iocoder.yudao.module.iot.enums.product.IotProductDeviceTypeEnum;
import cn.iocoder.yudao.module.iot.service.thingmodel.IotThingModelService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.PRODUCT_NOT_EXISTS;
import static cn.iocoder.yudao.module.iot.enums.ErrorCodeConstants.YUNFAN_TEMPLATE_SYNC_INVALID;

/**
 * 云帆 FDV6-W 物模型同步服务（自补，02 §1 / 05 §3.2）。
 *
 * <p>标准 {@code IotThirdPartyProductSupport.syncTemplate} 门禁 deviceType=3（三方云中转），
 * 云帆为方案② deviceType=0 直连，无法复用，故本服务自有同步逻辑：校验 deviceType=0 + protocolType=yunfan，
 * 落库模板标识 FALL_DETECTOR_FDV6W，再按模板幂等补齐缺失物模型（已存在标识原样跳过，不删除任何物模型/时序数据）。
 * 与标准同步互不影响（纯新增，IOT-18）。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: IotProductMapper（产品主档）、IotThingModelService.createThingModel（@Lazy 破循环）
 * state: 模板标识落 iot_product.third_party_model_template；物模型落 iot_thing_model（MySQL 单事务）
 * idempotency: 同一产品重复同步不重复创建（已存在标识跳过）；updateById 仅写非 null 字段，避开 lambda 列名缓存
 * failure: 产品不存在 / 非云帆直连类型（错误码 1-050-016 段）
 * verification: YunfanThingModelSyncServiceTest（类型门禁/幂等补齐/落库）；真实独立部署待验收（IOT-17）
 */
@Slf4j
@Service
public class YunfanThingModelSyncService {

    /** 云帆协议类型标识（方案②：deviceType=0 + 分类「云帆」+ protocolType=yunfan）。 */
    public static final String PROTOCOL_TYPE = "yunfan";

    @Resource
    private IotProductMapper products;
    @Resource
    @Lazy
    private IotThingModelService models;

    /** 同步结果：模板标识、模板名称、本次新建数量、同步后物模型总数（镜像标准 SyncResult）。 */
    public record SyncResult(String templateKey, String templateName, int createdCount, int totalCount) {}

    /**
     * 同步云帆物模型模板到指定产品（单产品单模板 FALL_DETECTOR_FDV6W）。
     * 先落库模板标识使采集/发布不再依赖分类名，再幂等补齐缺失物模型；不触碰时序库（超级表由产品发布流程创建）。
     *
     * <p>【2026-11-23 定版】物模型按模板<b>上报字段集</b>（{@code reportDefinitions()}，监测 9 字段）创建：
     * TD 写入链路（saveDeviceProperty）以数据库物模型为准过滤，模型=超级表列=采集投影三者同源；
     * 配置/信息 13 字段不进物模型/TD（get 命令应答展示于命令日志与维护页快照），get/set 校验仍用模板全量 identifiers。
     */
    @Transactional(rollbackFor = Exception.class)
    public SyncResult syncTemplate(Long productId) {
        IotProductDO product = products.selectById(productId);
        if (product == null) {
            throw exception(PRODUCT_NOT_EXISTS);
        }
        // 云帆门禁：deviceType=0 直连 + protocolType=yunfan（区别于标准三方 deviceType=3）
        if (!Objects.equals(product.getDeviceType(), IotProductDeviceTypeEnum.DIRECT.getType())
                || !PROTOCOL_TYPE.equals(product.getProtocolType())) {
            throw exception(YUNFAN_TEMPLATE_SYNC_INVALID);
        }
        IotThirdPartyModelTemplateEnum template = IotThirdPartyModelTemplateEnum.FALL_DETECTOR_FDV6W;
        // 1. 落库模板选择（updateById 默认只更新非 null 字段，仅写该列；可无 Spring 上下文单测）
        products.updateById(new IotProductDO().setId(productId).setThirdPartyModelTemplate(template.name()));
        product.setThirdPartyModelTemplate(template.name());
        // 2. 按模板幂等补齐缺失物模型；已存在标识原样保留
        int created = fillMissingModels(product, template);
        int total = models.getThingModelListByProductId(productId).size();
        log.info("[云帆物模型同步] productId={} template={} created={} total={}",
                productId, template.name(), created, total);
        return new SyncResult(template.name(), template.categoryName(), created, total);
    }

    /** 遍历模板上报字段集定义，跳过已存在标识，仅创建缺失物模型（幂等；不校验冲突——云帆为全新固定模板，无历史物模型）。 */
    private int fillMissingModels(IotProductDO product, IotThirdPartyModelTemplateEnum template) {
        Map<String, IotThingModelDO> existing = new HashMap<>();
        models.getThingModelListByProductId(product.getId()).forEach(x -> existing.put(x.getIdentifier(), x));
        int created = 0;
        for (Map<String, Object> def : template.reportDefinitions()) {
            String identifier = (String) def.get("identifier");
            if (existing.containsKey(identifier)) {
                continue;
            }
            IotThingModelSaveReqVO req =
                    JsonUtils.parseObject(JsonUtils.toJsonString(def), IotThingModelSaveReqVO.class);
            req.setProductId(product.getId());
            req.setProductKey(product.getProductKey());
            models.createThingModel(req);
            created++;
        }
        return created;
    }
}