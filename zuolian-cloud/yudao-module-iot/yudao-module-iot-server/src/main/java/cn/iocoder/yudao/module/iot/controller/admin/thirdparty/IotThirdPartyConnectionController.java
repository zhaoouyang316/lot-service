package cn.iocoder.yudao.module.iot.controller.admin.thirdparty;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

import cn.iocoder.yudao.framework.apilog.core.annotation.ApiAccessLog;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.iot.controller.admin.thirdparty.vo.IotThirdPartyConnectionSaveReqVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.product.IotProductDO;
import cn.iocoder.yudao.module.iot.dal.mysql.product.IotProductMapper;
import cn.iocoder.yudao.module.iot.service.thirdparty.*;

import jakarta.annotation.Resource;
import jakarta.validation.Valid;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/iot/third-party-connection")
public class IotThirdPartyConnectionController {
    @Resource private IotThirdPartyConnectionService service;
    @Resource private IotThirdPartyCollector collector;
    @Resource private IotProductMapper products;

    @GetMapping("/list")
    @PreAuthorize("@ss.hasPermission('iot:third-party-connection:query')")
    public CommonResult<List<Map<String, Object>>> list(
            @RequestParam(required = false) String name) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (var c : service.list(name)) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("id", c.getId());
            r.put("name", c.getName());
            r.put("adapterType", c.getAdapterType());
            r.put("brokerUri", c.getBrokerUri());
            r.put("username", c.getUsername());
            r.put("deviceIds", c.getDeviceIds());
            r.put("status", c.getStatus());
            r.put("remark", c.getRemark());
            r.put("templateVersion", c.getTemplateVersion());
            r.put("hasPassword", c.getPasswordEncrypted() != null);
            // [IOT-DEPLOY] 2026-11-14 及时优（jsy）纯新增字段与状态：无 MQTT 会话，状态显示「回调模式」（避免误显「未连接」）。
            r.put("hasCallbackSecret", c.getCallbackSecretEncrypted() != null);
            r.put("subscriptionId", c.getSubscriptionId());
            r.putAll(collector.state(c.getId()));
            if ("jsy".equals(c.getAdapterType())) r.put("connectionState", "回调模式");
            var product = products.selectOne(IotProductDO::getThirdPartyConnectionId, c.getId());
            r.put("productId", product == null ? null : product.getId());
            r.put("productName", product == null ? null : product.getName());
            result.add(r);
        }
        return success(result);
    }

    @PostMapping("/create")
    @PreAuthorize("@ss.hasPermission('iot:third-party-connection:create')")
    @ApiAccessLog(requestEnable = false)
    public CommonResult<Long> create(@Valid @RequestBody IotThirdPartyConnectionSaveReqVO req) {
        req.setId(null);
        return success(service.save(req));
    }

    @PutMapping("/update")
    @PreAuthorize("@ss.hasPermission('iot:third-party-connection:update')")
    @ApiAccessLog(requestEnable = false)
    public CommonResult<Boolean> update(@Valid @RequestBody IotThirdPartyConnectionSaveReqVO req) {
        if (req.getId() == null) throw IotThirdPartyConnectionService.invalid("缺少连接编号");
        service.save(req);
        return success(true);
    }

    @PostMapping("/test")
    @PreAuthorize("@ss.hasPermission('iot:third-party-connection:update')")
    public CommonResult<Boolean> test(@RequestParam Long id) {
        service.testConnection(id);
        return success(true);
    }

    @DeleteMapping("/delete")
    @PreAuthorize("@ss.hasPermission('iot:third-party-connection:delete')")
    public CommonResult<Boolean> delete(@RequestParam Long id) {
        service.delete(id);
        return success(true);
    }
}
