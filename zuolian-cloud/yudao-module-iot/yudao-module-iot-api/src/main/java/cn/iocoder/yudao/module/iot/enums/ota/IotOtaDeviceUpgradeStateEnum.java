package cn.iocoder.yudao.module.iot.enums.ota;

import cn.hutool.core.util.ArrayUtil;
import cn.iocoder.yudao.framework.common.core.ArrayValuable;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.Arrays;

/**
 * IoT OTA 设备升级状态枚举
 *
 * 后台「OTA 增量更新」设备视角的计算值（非 DB 字段）：
 * 比对 iot_device.firmwareId 与产品最新固件（iot_ota_firmware 按 id 降序第一条）后得出
 *
 * @author 芋道源码
 */
@RequiredArgsConstructor
@Getter
public enum IotOtaDeviceUpgradeStateEnum implements ArrayValuable<Integer> {

    UNREGISTERED(0), // 未登记固件
    PENDING(1), // 待升级
    LATEST(2), // 已是最新
    UPGRADING(3), // 升级中
    NO_FIRMWARE(4),; // 产品无固件

    public static final Integer[] ARRAYS = Arrays.stream(values())
            .map(IotOtaDeviceUpgradeStateEnum::getUpgradeState).toArray(Integer[]::new);

    /**
     * 状态
     */
    private final Integer upgradeState;

    @Override
    public Integer[] array() {
        return ARRAYS;
    }

    public static IotOtaDeviceUpgradeStateEnum of(Integer upgradeState) {
        return ArrayUtil.firstMatch(o -> o.getUpgradeState().equals(upgradeState), values());
    }

}
