package cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol;

import java.util.Arrays;

/**
 * 维森感知协议帧（解码后的不可变模型）。
 *
 * @param scCode 设备 SC 编号（4B 小端无符号，0~4294967295）
 * @param time   设备时间（4B 小端 Unix 秒，无符号按 long 存储）
 * @param cmd    命令码
 * @param data   DATA（可为空数组，不可为 null）
 */
public record WeisensingFrame(long scCode, long time, int cmd, byte[] data) {

    public WeisensingFrame {
        if (scCode < 0 || scCode > 0xFFFFFFFFL) {
            throw new IllegalArgumentException("scCode out of uint32 range: " + scCode);
        }
        if (time < 0 || time > 0xFFFFFFFFL) {
            throw new IllegalArgumentException("time out of uint32 range: " + time);
        }
        if (data == null) {
            data = new byte[0];
        }
    }

    /** DATA 长度。 */
    public int dataLength() {
        return data.length;
    }

    /** LEN 字段值 = CMD(1) + DATA + CRC(2)。 */
    public int len() {
        return 1 + data.length + 2;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof WeisensingFrame that)) {
            return false;
        }
        return scCode == that.scCode && time == that.time && cmd == that.cmd
                && Arrays.equals(data, that.data);
    }

    @Override
    public int hashCode() {
        int result = Long.hashCode(scCode);
        result = 31 * result + Long.hashCode(time);
        result = 31 * result + cmd;
        result = 31 * result + Arrays.hashCode(data);
        return result;
    }

    @Override
    public String toString() {
        return "WeisensingFrame{sc=%d, time=%d, cmd=0x%02X, dataLen=%d}"
                .formatted(scCode, time, cmd & 0xFF, data.length);
    }
}
