package cn.iocoder.yudao.module.iot.service.thirdparty;

import cn.iocoder.yudao.module.iot.core.thirdparty.ZhongwuyunIotAdapter.Observation;

import java.util.*;

/** 每个供应商提供主题和标准属性转换；物模型由产品分类枚举选择。 */
public interface IotThirdPartyAdapter {
    String type();

    String topic(String device);

    Optional<Observation> convert(String topic, String device, byte[] payload) throws Exception;

}
