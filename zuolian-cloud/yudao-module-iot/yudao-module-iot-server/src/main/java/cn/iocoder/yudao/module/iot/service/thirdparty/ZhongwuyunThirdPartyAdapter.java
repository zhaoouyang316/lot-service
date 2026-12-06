package cn.iocoder.yudao.module.iot.service.thirdparty;

import cn.iocoder.yudao.module.iot.core.thirdparty.ZhongwuyunIotAdapter;

import org.springframework.stereotype.Component;

import java.util.*;

@Component
public class ZhongwuyunThirdPartyAdapter implements IotThirdPartyAdapter {
    private final ZhongwuyunIotAdapter delegate = new ZhongwuyunIotAdapter();

    public String type() {
        return "zhongwuyun";
    }

    public String topic(String device) {
        return "v1/monitor/devices/" + device + "/stream";
    }

    public Optional<ZhongwuyunIotAdapter.Observation> convert(
            String topic, String device, byte[] body) throws Exception {
        return delegate.convert(topic, device, body);
    }

}
