package cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CRC-16/USB 单测。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone; verification=本类
 */
class WeisensingCrc16UsbTest {

    /**
     * CRC-16/USB 标准目录向量：check("123456789") = 0xB4C8（= MODBUS 0x4B37 ^ 0xFFFF）。
     * 文档示例值 0x4B37 为 MODBUS（无 xorout）口径，与真机固件不一致；真机实测定案
     * （1111008013 0x01 帧尾 0x4AC7 = MODBUS 0xB538 ^ 0xFFFF，§12-Q15 预言命中）加回 xorout。
     */
    @Test
    void standardCheckValue() {
        assertThat(WeisensingCrc16Usb.compute("123456789".getBytes(StandardCharsets.US_ASCII)))
                .isEqualTo(0xB4C8);
    }

    /** 空输入：init 0xFFFF ^ xorout 0xFFFF = 0x0000。 */
    @Test
    void emptyInput() {
        assertThat(WeisensingCrc16Usb.compute(new byte[0])).isEqualTo(0x0000);
    }

    /** 偏移重载与整段计算一致。 */
    @Test
    void offsetOverloadMatches() {
        byte[] bytes = new byte[32];
        new java.util.Random(42).nextBytes(bytes);
        int off = 5;
        int len = 20;
        byte[] slice = java.util.Arrays.copyOfRange(bytes, off, off + len);
        assertThat(WeisensingCrc16Usb.compute(bytes, off, len))
                .isEqualTo(WeisensingCrc16Usb.compute(slice));
    }

    /** 单字节翻转产生不同 CRC（敏感性）。 */
    @Test
    void singleBitFlipChangesCrc() {
        byte[] a = "123456789".getBytes(StandardCharsets.US_ASCII);
        byte[] b = a.clone();
        b[3] ^= 0x01;
        assertThat(WeisensingCrc16Usb.compute(a)).isNotEqualTo(WeisensingCrc16Usb.compute(b));
    }
}
