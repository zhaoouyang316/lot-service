package cn.iocoder.yudao.module.iot.service.thirdparty;

import static cn.iocoder.yudao.module.iot.service.thirdparty.IotThirdPartyConnectionService.invalid;

import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.iot.controller.admin.product.vo.product.IotProductSaveReqVO;
import cn.iocoder.yudao.module.iot.controller.admin.thingmodel.vo.IotThingModelSaveReqVO;
import cn.iocoder.yudao.module.iot.core.thirdparty.IotThirdPartyModelTemplateEnum;
import cn.iocoder.yudao.module.iot.dal.mysql.product.IotProductCategoryMapper;
import cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO;
import cn.iocoder.yudao.module.iot.dal.mysql.device.IotDeviceMapper;
import cn.iocoder.yudao.module.iot.dal.mysql.product.IotProductMapper;
import cn.iocoder.yudao.module.iot.service.thingmodel.IotThingModelService;

import com.fasterxml.jackson.databind.JsonNode;

import jakarta.annotation.Resource;

import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.util.*;

@Service
public class IotThirdPartyProductSupport {
    @Resource private IotThirdPartyConnectionService connections;
    @Resource private IotProductMapper products;
    @Resource private IotProductCategoryMapper categories;
    @Resource private IotDeviceMapper devices;
    @Resource @Lazy private IotThingModelService models;

    public void validate(IotProductSaveReqVO req, IotProductDO old) {
        if (old != null && !Objects.equals(old.getDeviceType(), req.getDeviceType()))
            throw invalid("产品设备类型创建后不可变更");
        if (!Objects.equals(req.getDeviceType(), 3)) {
            if (req.getThirdPartyConnectionId() != null) throw invalid("仅三方设备可绑定三方连接");
            return;
        }
        // [IOT-DEPLOY] 2026-11-13 维森感知等私有 TCP 协议设备走「直连设备」类型（deviceType=0，
        // 协议类型填 tcp），不占三方设备语义；三方设备仍必绑三方连接（中物云链路，IOT-18）。
        if (req.getThirdPartyConnectionId() == null) throw invalid("请选择三方设备连接");
        // 模板不再由产品分类决定，改为创建产品后在「同步物模型」中手动选择；此处仅校验分类本身有效且启用
        validateCategoryEnabled(req.getCategoryId());
        var config = connections.lock(req.getThirdPartyConnectionId());
        // [IOT-DEPLOY] 2026-11-14 放行及时优（jsy）：模板枚举已含 JSY_HEALTH_DEVICE，纯新增白名单项，中物云行为不变（IOT-18，Q10 授权）。
        if (!Set.of("zhongwuyun", "jsy").contains(config.getAdapterType())) throw invalid("当前枚举模板仅适配中物云或及时优");
        // 已显式选择模板的产品，分类不再决定模板，因此允许切换分类；
        // 尚未选择模板的产品仍靠分类名回退，切换分类会改变模板，故保留原有保护
        if (old != null && !Objects.equals(old.getCategoryId(), req.getCategoryId())
                && old.getThirdPartyModelTemplate() == null
                && (old.getStatus() == 1 || devices.selectCountByProductId(old.getId()) > 0
                    || !models.getThingModelListByProductId(old.getId()).isEmpty()))
            throw invalid("该三方产品已有物模型、设备或已发布，不能直接切换分类模板，请新建对应分类产品");
        var bound =
                products.selectOne(
                        IotProductDO::getThirdPartyConnectionId, req.getThirdPartyConnectionId());
        if (bound != null && !Objects.equals(bound.getId(), req.getId()))
            throw invalid("该连接已绑定其他产品");
        if (old != null
                && !Objects.equals(old.getThirdPartyConnectionId(), req.getThirdPartyConnectionId())
                && (old.getStatus() == 1 || devices.selectCountByProductId(old.getId()) > 0))
            throw invalid("产品已发布或已有设备，不能切换连接");
        req.setProtocolType("mqtt");
        req.setSerializeType("json");
        req.setRegisterEnabled(false);
    }

    /**
     * [IOT-DEPLOY] 确定产品使用的三方物模型模板（IOT-18 三方隔离：仅 deviceType=3 的产品会走到这里）。
     * 依赖：iot_product.third_party_model_template（sql/third-party-model-template-mysql57.sql）
     * 状态：优先用产品在「同步物模型」中手动选择的模板；该字段为空时回退按产品分类名匹配，已有产品采集不中断
     * 幂等：纯读取，无副作用
     * 验证：mvn -pl yudao-module-iot/yudao-module-iot-server test -Dtest=IotThirdPartyModelTemplateTest
     */
    public IotThirdPartyModelTemplateEnum modelFor(IotProductDO product) {
        var chosen = IotThirdPartyModelTemplateEnum.forKey(product.getThirdPartyModelTemplate());
        if (chosen.isPresent()) return chosen.get();
        return modelForCategory(product.getCategoryId(), false);
    }

    /** 仅校验产品分类存在且启用；模板由「同步物模型」手动选择，不再要求分类名匹配模板。 */
    private void validateCategoryEnabled(Long categoryId) {
        var category = categoryId == null ? null : categories.selectById(categoryId);
        if (category == null || !Objects.equals(category.getStatus(), 0)) throw invalid("请选择有效且启用的产品分类");
    }

    private IotThirdPartyModelTemplateEnum modelForCategory(Long categoryId, boolean requireEnabled) {
        var category = categoryId == null ? null : categories.selectById(categoryId);
        if (category == null || (requireEnabled && !Objects.equals(category.getStatus(), 0))) throw invalid("请选择有效且启用的产品分类");
        return IotThirdPartyModelTemplateEnum.forCategory(category.getName())
                .orElseThrow(() -> invalid("该产品尚未选择三方物模型模板，请在「物模型」页点击「同步物模型」选择；如需新模板请扩展IotThirdPartyModelTemplateEnum"));
    }

    public void ensureModel(IotProductDO product) {
        ensureModelReturningCount(product);
    }

    /**
     * 与 {@link #ensureModel(IotProductDO)} 完全同一套逻辑（非三方直接返回、只补缺失、冲突即报错），
     * 额外返回本次新建的物模型数量，供「同步物模型」把结果反馈给前端。
     */
    public int ensureModelReturningCount(IotProductDO product) {
        if (!Objects.equals(product.getDeviceType(), 3)) return 0;
        var old =
                new HashMap<
                        String,
                        cn.iocoder.yudao.module.iot.dal.dataobject.thingmodel.IotThingModelDO>();
        models.getThingModelListByProductId(product.getId())
                .forEach(x -> old.put(x.getIdentifier(), x));
        var template = modelFor(product).definitions();
        for (var def : template) {
            var existing = old.get(def.get("identifier"));
            if (existing == null) {
                if (product.getStatus() == 1) throw invalid("已发布产品缺少模板字段，请先撤销发布并同步模板");
                continue;
            }
            JsonNode expected = JsonUtils.parseTree(JsonUtils.toJsonString(def.get("property")));
            JsonNode actual = JsonUtils.parseTree(JsonUtils.toJsonString(existing.getProperty()));
            if (existing.getType() != 1
                    || !expected.path("dataType").equals(actual.path("dataType"))
                    || !compatible(actual, expected, true))
                throw invalid("已有物模型与三方模板冲突：" + def.get("identifier"));
        }
        int created = 0;
        for (var def : template) {
            if (old.containsKey(def.get("identifier"))) continue;
            var req =
                    JsonUtils.parseObject(
                            JsonUtils.toJsonString(def), IotThingModelSaveReqVO.class);
            req.setProductId(product.getId());
            req.setProductKey(product.getProductKey());
            models.createThingModel(req);
            created++;
        }
        return created;
    }

    private boolean compatible(JsonNode actual, JsonNode expected, boolean root) {
        if (expected.isObject()) {
            var it = expected.fields();
            while (it.hasNext()) {
                var f = it.next();
                if (!root && "dataType".equals(f.getKey())) continue;
                if (!compatible(actual.path(f.getKey()), f.getValue(), false)) return false;
            }
            return true;
        }
        if (expected.isArray()) {
            if (!actual.isArray() || actual.size() != expected.size()) return false;
            for (int i = 0; i < expected.size(); i++)
                if (!compatible(actual.get(i), expected.get(i), false)) return false;
            return true;
        }
        return actual.equals(expected);
    }

    /** 同步结果：模板标识、模板名称、本次新建数量、同步后物模型总数。 */
    public record SyncResult(String templateKey, String templateName, int createdCount, int totalCount) {}

    /**
     * [IOT-DEPLOY] 同步三方物模型模板到指定产品（IOT-18 三方隔离：仅 deviceType=3）。
     * 依赖：iot_product.third_party_model_template（sql/third-party-model-template-mysql57.sql）、IotThingModelService.createThingModel
     * 状态：先把选中的模板标识落库，再按模板补齐缺失物模型；已存在的属性原样保留，不删除任何物模型与时序数据
     * 幂等：同一模板重复调用不会重复创建（ensureModel 跳过已存在标识）；MySQL 部分在单事务内；
     *      TDengine 超级表仍由产品发布流程（updateProductStatus）创建，本方法不触碰时序库
     * 验证：mvn -pl yudao-module-iot/yudao-module-iot-server test -Dtest=IotThirdPartyModelTemplateTest
     */
    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public SyncResult syncTemplate(Long productId, String templateKey) {
        var product = products.selectById(productId);
        if (product == null) throw invalid("产品不存在");
        if (!Objects.equals(product.getDeviceType(), 3)) throw invalid("仅三方设备产品支持同步物模型模板");
        var template = IotThirdPartyModelTemplateEnum.forKey(templateKey)
                .orElseThrow(() -> invalid("物模型模板不存在，请重新选择"));
        // 1. 落库模板选择，使采集与后续发布不再依赖产品分类名
        // 用 updateById 而非 LambdaUpdateWrapper：默认只更新非 null 字段，因此仅该字段被写入；
        // 同时避开 lambda 列名缓存，使本方法可在无 Spring 上下文的单元测试中直接验证
        products.updateById(new IotProductDO().setId(productId).setThirdPartyModelTemplate(template.name()));
        product.setThirdPartyModelTemplate(template.name());
        // 2. 按模板补齐缺失物模型；已存在的属性保持原样（已发布产品缺字段时由 ensureModel 报错）
        int created = ensureModelReturningCount(product);
        int total = models.getThingModelListByProductId(productId).size();
        return new SyncResult(template.name(), template.categoryName(), created, total);
    }
}
