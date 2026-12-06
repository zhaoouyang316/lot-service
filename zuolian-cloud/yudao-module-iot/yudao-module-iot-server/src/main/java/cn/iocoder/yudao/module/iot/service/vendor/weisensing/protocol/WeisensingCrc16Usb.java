package cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol;

/**
 * 维森感知协议帧 CRC（反射算法，poly 0x8005（反射 0xA001）、init 0xFFFF、refin/refout true、xorout 0xFFFF）。
 *
 * <p>⚠️ 端序/口径双坑（真机联调 2026-11-13 定案）：文档示例值 check("123456789")=0x4B37 为 MODBUS（无 xorout），
 * 但真机固件（1111008013，0x01 帧 138B）实测帧尾 0x4AC7 = MODBUS 结果 0xB538 ^ 0xFFFF——设备按「CRC-16/USB」
 * 参数名实现（带 xorout）。示例值与固件实现不一致，以真机为准：加回 xorout（§12-Q15 预言命中，一行改动）。
 * 模拟器/编码器/解码器共用本类，口径天然一致。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: 无（纯静态算法）
 * verification: WeisensingCrc16UsbTest#standardCheckValue
 */
public final class WeisensingCrc16Usb {

    private WeisensingCrc16Usb() {
    }

    /**
     * 计算协议 CRC（CRC-16/USB 口径：MODBUS 反射算法 + xorout 0xFFFF，真机 2026-11-13 实测定案）。
     *
     * @param bytes 数据
     * @param off   起始偏移
     * @param len   字节数
     * @return CRC 值（0~0xFFFF，写入线上时按大端）
     */
    public static int compute(byte[] bytes, int off, int len) {
        int crc = 0xFFFF;
        int end = off + len;
        for (int i = off; i < end; i++) {
            crc ^= bytes[i] & 0xFF;
            for (int b = 0; b < 8; b++) {
                crc = (crc & 1) != 0 ? (crc >>> 1) ^ 0xA001 : crc >>> 1;
            }
        }
        return crc ^ 0xFFFF;
    }

    /** 便捷重载：整段计算。 */
    public static int compute(byte[] bytes) {
        return compute(bytes, 0, bytes.length);
    }
}
