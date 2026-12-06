package cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol;

import java.nio.charset.StandardCharsets;

/**
 * 维森上行 DATA 载荷解析器（§4.4，防御式：长度不足截断、多余忽略，异常不外抛）。
 *
 * <p>覆盖 P0 三类结构化载荷：0x01 设备基本信息、0x02 状态心跳（server_address 回显确认用，
 * §5.5）、0x04 实时体征（thing.property.post 属性来源）。其余小载荷（0x07/0x0A/0x0B 等）由
 * handler 直接读字节，无需解析器。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: 无（纯静态解析）
 * verification: WeisensingPayloadParsersTest
 */
public final class WeisensingPayloadParsers {

    private WeisensingPayloadParsers() {
    }

    // ---------- 结果模型 ----------

    /** 0x01 设备基本信息（字段缺失时为 null）。 */
    public record DeviceInfo(
            long scCode,
            String productionDate,
            Integer appVersion,
            Integer bootVersion,
            String wifiMac,
            String bluetoothMac,
            String iccid,
            Integer networkType,
            Integer bloodPressureAuthorized,
            Integer sleepAuthorized,
            Integer sensorStatus,
            Integer wifiIpMode,
            String wifiIp,
            String wifiNetmask,
            String wifiGateway) {
    }

    /** 0x02 状态心跳（server_address/port 为 0x6A 改配的长期回显确认，§5.5）。 */
    public record Heartbeat(
            Integer appVersion,
            Integer bootVersion,
            String wifiSsid,
            String wifiPassword,
            String wifiMac,
            String serverAddress,
            Integer serverPort,
            String bluetoothMac,
            String iccid,
            Integer networkType,
            Integer bloodPressureAuthorized,
            Integer sleepAuthorized,
            Integer sensorStatus) {
    }

    /**
     * 0x04 实时体征（无效标记字段为 null：HR/BR=0xFF、Temp=0xAAAA）。
     *
     * <p>bedStatus 保留原始 IsBed 值：0 离床 / 1 在床 / 2 在床异常（BED_ABNORMAL 告警判定源，§5.3）。
     */
    public record VitalSign(
            int sequence,
            int bedStatus,
            Integer heartRate,
            Integer breathRate,
            Integer bodyMotion,
            Integer liquid,
            Double temperatureCelsius) {
    }

    // ---------- 0x01 设备基本信息 ----------

    /**
     * 解析 0x01 DATA：SC(4B LE) + 生产日期(8B ASCII) + AppVer(2B LE) + WiFiMac(18B 含\0) +
     * 蓝牙Mac(18B 含\0) + BootVer(2B LE) + ICCID(20B) + 网络状态/血压/睡眠/传感器/IP模式(各1B) +
     * {@code IP\0 ; 掩码\0 ; 网关\0}。
     */
    public static DeviceInfo parseDeviceInfo(byte[] data) {
        if (data == null || data.length < 4) {
            return null;
        }
        long sc = u32le(data, 0);
        String productionDate = asciiFixed(data, 4, 8);
        Integer appVersion = data.length >= 14 ? u16le(data, 12) : null;
        String wifiMac = data.length >= 32 ? asciiZ(data, 14, 18) : null;
        String bluetoothMac = data.length >= 50 ? asciiZ(data, 32, 18) : null;
        Integer bootVersion = data.length >= 52 ? u16le(data, 50) : null;
        String iccid = data.length >= 72 ? asciiFixed(data, 52, 20) : null;
        Integer networkType = data.length >= 73 ? unsigned(data[72]) : null;
        Integer bloodPressure = data.length >= 74 ? unsigned(data[73]) : null;
        Integer sleep = data.length >= 75 ? unsigned(data[74]) : null;
        Integer sensor = data.length >= 76 ? unsigned(data[75]) : null;
        Integer ipMode = data.length >= 77 ? unsigned(data[76]) : null;
        // 尾部 IP\0 ; 掩码\0 ; 网关\0
        String wifiIp = null;
        String netmask = null;
        String gateway = null;
        if (data.length >= 79) {
            String[] tail = splitZSegments(data, 77);
            if (tail.length > 0) {
                wifiIp = tail[0];
            }
            if (tail.length > 1) {
                netmask = tail[1];
            }
            if (tail.length > 2) {
                gateway = tail[2];
            }
        }
        return new DeviceInfo(sc, productionDate, appVersion, bootVersion, wifiMac, bluetoothMac,
                iccid, networkType, bloodPressure, sleep, sensor, ipMode, wifiIp, netmask, gateway);
    }

    // ---------- 0x02 状态心跳 ----------

    /**
     * 解析 0x02 DATA（分号混合结构，顺序游标）：
     * {@code AppVer(2B) ';' BootVer(2B) ';' SSID\0 ';' 密码\0 ';' WiFiMac(18B) ';'
     * 服务器地址\0 ';' PORT(2B BE) ';' 蓝牙Mac(18B) ICCID(20B) 网络/血压/睡眠/传感器(各1B)}。
     */
    public static Heartbeat parseHeartbeat(byte[] data) {
        if (data == null || data.length < 6) {
            return null;
        }
        int i = 0;
        Integer appVersion = null;
        Integer bootVersion = null;
        String ssid = null;
        String password = null;
        String wifiMac = null;
        String serverAddress = null;
        Integer serverPort = null;
        try {
            appVersion = u16le(data, 0);
            bootVersion = u16le(data, 3);
            i = 6;
            int[] cursor = {i};
            ssid = readZ(data, cursor);
            expectSeparator(data, cursor, "ssid");
            password = readZ(data, cursor);
            expectSeparator(data, cursor, "password");
            wifiMac = asciiZ(data, cursor[0], 18);
            cursor[0] += 18;
            expectSeparator(data, cursor, "wifiMac");
            serverAddress = readZ(data, cursor);
            expectSeparator(data, cursor, "serverAddress");
            serverPort = u16be(data, cursor[0]);
            cursor[0] += 2;
            expectSeparator(data, cursor, "serverPort");
            String bluetoothMac = asciiZ(data, cursor[0], 18);
            cursor[0] += 18;
            String iccid = data.length >= cursor[0] + 20 ? asciiFixed(data, cursor[0], 20) : null;
            cursor[0] += 20;
            Integer network = data.length > cursor[0] ? unsigned(data[cursor[0]]) : null;
            Integer blood = data.length > cursor[0] + 1 ? unsigned(data[cursor[0] + 1]) : null;
            Integer sleep = data.length > cursor[0] + 2 ? unsigned(data[cursor[0] + 2]) : null;
            Integer sensor = data.length > cursor[0] + 3 ? unsigned(data[cursor[0] + 3]) : null;
            return new Heartbeat(appVersion, bootVersion, ssid, password, wifiMac, serverAddress,
                    serverPort, bluetoothMac, iccid, network, blood, sleep, sensor);
        } catch (TruncatedPayload e) {
            // 防御式：结构断裂时保留已解析前缀字段
            return new Heartbeat(appVersion, bootVersion, ssid, password, wifiMac, serverAddress,
                    serverPort, null, null, null, null, null, null);
        }
    }

    // ---------- 0x04 实时体征 ----------

    /**
     * 解析 0x04 DATA（11B：Number 2B 大端 + IsBed + HR + BR + Motion + Liquid + Temp×100 2B 大端 +
     * 预留 0xFF×2；LEN 以实际为准防御式，§4.4 Q2）。
     */
    public static VitalSign parseVitalSign(byte[] data) {
        if (data == null || data.length < 9) {
            return null;
        }
        int sequence = u16be(data, 0);
        int bedStatus = unsigned(data[2]);
        Integer heartRate = unsigned(data[3]) == 0xFF ? null : unsigned(data[3]);
        Integer breathRate = unsigned(data[4]) == 0xFF ? null : unsigned(data[4]);
        Integer motion = unsigned(data[5]);
        Integer liquid = unsigned(data[6]);
        int rawTemp = u16be(data, 7);
        Double temperature = rawTemp == 0xAAAA ? null : rawTemp / 100.0;
        return new VitalSign(sequence, bedStatus, heartRate, breathRate, motion, liquid, temperature);
    }

    // ---------- 0x64 时间同步编码 ----------

    /** 0x64 DATA：yyyyMMddHHmmss ASCII 14B（0x03 应答与命令下发共用）。 */
    public static byte[] formatTimeSyncData() {
        return java.time.LocalDateTime.now()
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                .getBytes(StandardCharsets.US_ASCII);
    }

    // ---------- 0x0A / 0x0B（OTA，§4.4） ----------

    /** 解析 0x0A DATA：包号 4B 大端（尾部状态 1B 恘 0 不参与判定；长度不足返回 null）。 */
    public static Integer parseOtaPackRequest(byte[] data) {
        if (data == null || data.length < 4) {
            return null;
        }
        return ((data[0] & 0xFF) << 24) | ((data[1] & 0xFF) << 16) | ((data[2] & 0xFF) << 8) | (data[3] & 0xFF);
    }

    /** 解析 0x0B DATA：网络状态 1B（0x00 WiFi / 0x01 4G；长度不足返回 null）。 */
    public static Integer parseOtaUpgradeRequest(byte[] data) {
        if (data == null || data.length < 1) {
            return null;
        }
        return unsigned(data[0]);
    }

    // ---------- 版本编码（val = (day<<11)|(month<<6)|(year-2000)） ----------

    /** 版本值 → 展示串（如 2026.11.03）。 */
    public static String formatVersion(int versionValue) {
        int day = (versionValue >> 11) & 0x1F;
        int month = (versionValue >> 6) & 0x1F;
        int year = 2000 + (versionValue & 0x3F);
        return "%04d.%02d.%02d".formatted(year, month, day);
    }

    // ---------- 基础读取 ----------

    private static int unsigned(byte b) {
        return b & 0xFF;
    }

    private static int u16le(byte[] data, int off) {
        return (data[off] & 0xFF) | ((data[off + 1] & 0xFF) << 8);
    }

    private static int u16be(byte[] data, int off) {
        return ((data[off] & 0xFF) << 8) | (data[off + 1] & 0xFF);
    }

    private static long u32le(byte[] data, int off) {
        return (data[off] & 0xFFL) | ((data[off + 1] & 0xFFL) << 8)
                | ((data[off + 2] & 0xFFL) << 16) | ((data[off + 3] & 0xFFL) << 24);
    }

    /** 定长 ASCII（无 \0 前缀，直接截取）。 */
    private static String asciiFixed(byte[] data, int off, int len) {
        if (off + len > data.length) {
            return null;
        }
        return new String(data, off, len, StandardCharsets.US_ASCII).trim();
    }

    /** 定长 ASCII，遇 \0 截断（MAC 18B 含 \0 场景）。 */
    private static String asciiZ(byte[] data, int off, int len) {
        if (off + len > data.length) {
            return null;
        }
        int end = off;
        int limit = off + len;
        while (end < limit && data[end] != 0) {
            end++;
        }
        return new String(data, off, end - off, StandardCharsets.US_ASCII).trim();
    }

    /** 从游标读 \0 结尾串（不越界抛 Truncated）。 */
    private static String readZ(byte[] data, int[] cursor) {
        int end = cursor[0];
        while (end < data.length && data[end] != 0) {
            end++;
        }
        if (end >= data.length) {
            throw new TruncatedPayload();
        }
        String value = new String(data, cursor[0], end - cursor[0], StandardCharsets.US_ASCII).trim();
        cursor[0] = end + 1;
        return value;
    }

    private static void expectSeparator(byte[] data, int[] cursor, String field) {
        if (cursor[0] >= data.length || data[cursor[0]] != WeisensingProtocolConstants.SEPARATOR) {
            throw new TruncatedPayload();
        }
        cursor[0]++;
    }

    /** 尾部 {@code IP\0 ; 掩码\0 ; 网关\0} 段切分（宽松：缺分隔符时按 \0 切）。 */
    private static String[] splitZSegments(byte[] data, int from) {
        java.util.List<String> parts = new java.util.ArrayList<>(3);
        int i = from;
        while (i < data.length && parts.size() < 3) {
            int end = i;
            while (end < data.length && data[end] != 0) {
                end++;
            }
            if (end > i) {
                parts.add(new String(data, i, end - i, StandardCharsets.US_ASCII).trim());
            }
            i = end + 1;
            if (i < data.length && data[i] == WeisensingProtocolConstants.SEPARATOR) {
                i++;
            }
        }
        return parts.toArray(new String[0]);
    }

    /** 结构断裂信号（内部防御用）。 */
    private static final class TruncatedPayload extends RuntimeException {
        private TruncatedPayload() {
            super(null, null, false, false);
        }
    }
}
