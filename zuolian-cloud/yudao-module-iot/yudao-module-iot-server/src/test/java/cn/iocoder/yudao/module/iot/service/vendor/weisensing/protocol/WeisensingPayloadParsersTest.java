package cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 上行载荷解析单测（§4.4；手工拼装载荷字节，覆盖完整/截断/无效标记场景）。
 *
 * <p>[IOT-DEPLOY] owner=iot-server; modes=integrated,standalone; verification=本类
 */
class WeisensingPayloadParsersTest {

    // ---------- 0x01 设备基本信息 ----------

    private static byte[] deviceInfoPayload() {
        // SC(4LE) + 日期(8) + AppVer(2LE) + WiFiMac(18,含\0) + BTMac(18,含\0) + BootVer(2LE)
        // + ICCID(20) + 5×1B + IP\0 ; 掩码\0 ; 网关\0
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        out.write(0xD2); out.write(0x02); out.write(0x96); out.write(0x49); // SC=1234567890 LE
        out.writeBytes("20250601".getBytes(StandardCharsets.US_ASCII));
        out.write(0x63); out.write(0x26); // AppVer LE = 0x2663 = 9827
        byte[] wifiMac = new byte[18];
        System.arraycopy("AA:BB:CC:DD:EE:FF".getBytes(StandardCharsets.US_ASCII), 0, wifiMac, 0, 17);
        out.writeBytes(wifiMac);
        byte[] btMac = new byte[18];
        System.arraycopy("11:22:33:44:55:66".getBytes(StandardCharsets.US_ASCII), 0, btMac, 0, 17);
        out.writeBytes(btMac);
        out.write(0x01); out.write(0x20); // BootVer LE = 0x2001
        out.writeBytes("89860123456789012345".getBytes(StandardCharsets.US_ASCII)); // ICCID 20B
        out.write(0x01); // 网络状态 4G
        out.write(0x01); // 血压授权
        out.write(0x00); // 睡眠授权
        out.write(0x01); // 传感器状态
        out.write(0x00); // IP 模式 DHCP
        out.writeBytes("192.168.1.66".getBytes(StandardCharsets.US_ASCII));
        out.write(0x00); out.write(';');
        out.writeBytes("255.255.255.0".getBytes(StandardCharsets.US_ASCII));
        out.write(0x00); out.write(';');
        out.writeBytes("192.168.1.1".getBytes(StandardCharsets.US_ASCII));
        out.write(0x00);
        return out.toByteArray();
    }

    @Test
    void parseDeviceInfoFull() {
        WeisensingPayloadParsers.DeviceInfo info = WeisensingPayloadParsers.parseDeviceInfo(deviceInfoPayload());
        assertThat(info).isNotNull();
        assertThat(info.scCode()).isEqualTo(1234567890L);
        assertThat(info.productionDate()).isEqualTo("20250601");
        assertThat(info.appVersion()).isEqualTo(0x2663);
        assertThat(info.wifiMac()).isEqualTo("AA:BB:CC:DD:EE:FF");
        assertThat(info.bluetoothMac()).isEqualTo("11:22:33:44:55:66");
        assertThat(info.bootVersion()).isEqualTo(0x2001);
        assertThat(info.iccid()).isEqualTo("89860123456789012345");
        assertThat(info.networkType()).isEqualTo(1);
        assertThat(info.bloodPressureAuthorized()).isEqualTo(1);
        assertThat(info.sleepAuthorized()).isZero();
        assertThat(info.sensorStatus()).isEqualTo(1);
        assertThat(info.wifiIpMode()).isZero();
        assertThat(info.wifiIp()).isEqualTo("192.168.1.66");
        assertThat(info.wifiNetmask()).isEqualTo("255.255.255.0");
        assertThat(info.wifiGateway()).isEqualTo("192.168.1.1");
    }

    @Test
    void parseDeviceInfoTruncatedKeepsPrefix() {
        byte[] full = deviceInfoPayload();
        byte[] truncated = java.util.Arrays.copyOf(full, 50); // 截断在蓝牙 MAC 之后、BootVer 之前
        WeisensingPayloadParsers.DeviceInfo info = WeisensingPayloadParsers.parseDeviceInfo(truncated);
        assertThat(info).isNotNull();
        assertThat(info.wifiMac()).isEqualTo("AA:BB:CC:DD:EE:FF");
        assertThat(info.bluetoothMac()).isEqualTo("11:22:33:44:55:66");
        assertThat(info.bootVersion()).isNull(); // 截断之后为 null
        assertThat(info.wifiIp()).isNull();
    }

    @Test
    void parseDeviceInfoTooShortReturnsNull() {
        assertThat(WeisensingPayloadParsers.parseDeviceInfo(new byte[3])).isNull();
        assertThat(WeisensingPayloadParsers.parseDeviceInfo(null)).isNull();
    }

    // ---------- 0x02 状态心跳 ----------

    private static byte[] heartbeatPayload(String serverAddress, int portBe) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        out.write(0x63); out.write(0x26); // AppVer LE
        out.write(';');
        out.write(0x01); out.write(0x20); // BootVer LE
        out.write(';');
        out.writeBytes("HOME".getBytes(StandardCharsets.US_ASCII));
        out.write(0x00); out.write(';');
        out.writeBytes("pass1234".getBytes(StandardCharsets.US_ASCII));
        out.write(0x00); out.write(';');
        byte[] wifiMac = new byte[18];
        System.arraycopy("AA:BB:CC:DD:EE:FF".getBytes(StandardCharsets.US_ASCII), 0, wifiMac, 0, 17);
        out.writeBytes(wifiMac);
        out.write(';');
        out.writeBytes(serverAddress.getBytes(StandardCharsets.US_ASCII));
        out.write(0x00); out.write(';');
        out.write(portBe >> 8); out.write(portBe & 0xFF); // PORT 大端
        out.write(';');
        byte[] btMac = new byte[18];
        System.arraycopy("11:22:33:44:55:66".getBytes(StandardCharsets.US_ASCII), 0, btMac, 0, 17);
        out.writeBytes(btMac);
        out.writeBytes("89860123456789012345".getBytes(StandardCharsets.US_ASCII));
        out.write(0x00); // 网络 WiFi
        out.write(0x01); // 血压
        out.write(0x01); // 睡眠
        out.write(0x00); // 传感器
        return out.toByteArray();
    }

    @Test
    void parseHeartbeatFull() {
        WeisensingPayloadParsers.Heartbeat hb = WeisensingPayloadParsers
                .parseHeartbeat(heartbeatPayload("example.invalid", 48092));
        assertThat(hb).isNotNull();
        assertThat(hb.appVersion()).isEqualTo(0x2663);
        assertThat(hb.bootVersion()).isEqualTo(0x2001);
        assertThat(hb.wifiSsid()).isEqualTo("HOME");
        assertThat(hb.wifiPassword()).isEqualTo("pass1234");
        assertThat(hb.wifiMac()).isEqualTo("AA:BB:CC:DD:EE:FF");
        assertThat(hb.serverAddress()).isEqualTo("example.invalid");
        assertThat(hb.serverPort()).isEqualTo(48092);
        assertThat(hb.bluetoothMac()).isEqualTo("11:22:33:44:55:66");
        assertThat(hb.iccid()).isEqualTo("89860123456789012345");
        assertThat(hb.networkType()).isZero();
        assertThat(hb.bloodPressureAuthorized()).isEqualTo(1);
        assertThat(hb.sleepAuthorized()).isEqualTo(1);
        assertThat(hb.sensorStatus()).isZero();
    }

    @Test
    void parseHeartbeatTruncatedKeepsPrefix() {
        byte[] full = heartbeatPayload("example.invalid", 48092);
        byte[] truncated = java.util.Arrays.copyOf(full, 6 + 5 + 9 + 1); // 断在密码段
        WeisensingPayloadParsers.Heartbeat hb = WeisensingPayloadParsers.parseHeartbeat(truncated);
        assertThat(hb).isNotNull();
        assertThat(hb.appVersion()).isEqualTo(0x2663);
        assertThat(hb.wifiSsid()).isEqualTo("HOME");
        assertThat(hb.serverAddress()).isNull(); // 断点之后为 null
    }

    // ---------- 0x0A / 0x0B（OTA，§4.4） ----------

    @Test
    void parseOtaPackRequestBigEndian() {
        // 包号 0x00 00 01 00 = 256 + 状态恒 0
        assertThat(WeisensingPayloadParsers.parseOtaPackRequest(new byte[]{0, 0, 1, 0, 0})).isEqualTo(256);
        assertThat(WeisensingPayloadParsers.parseOtaPackRequest(new byte[]{(byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF}))
                .isEqualTo(0xFFFFFFFF); // int 负值：上层按包号范围校验
    }

    @Test
    void parseOtaPackRequestTruncated() {
        assertThat(WeisensingPayloadParsers.parseOtaPackRequest(null)).isNull();
        assertThat(WeisensingPayloadParsers.parseOtaPackRequest(new byte[3])).isNull();
    }

    @Test
    void parseOtaUpgradeRequestNetworkType() {
        assertThat(WeisensingPayloadParsers.parseOtaUpgradeRequest(new byte[]{0x00})).isZero(); // WiFi
        assertThat(WeisensingPayloadParsers.parseOtaUpgradeRequest(new byte[]{0x01})).isEqualTo(1); // 4G
        assertThat(WeisensingPayloadParsers.parseOtaUpgradeRequest(new byte[0])).isNull();
    }

    // ---------- 0x04 实时体征 ----------

    @Test
    void parseVitalSignFull() {
        byte[] data = new byte[11];
        data[0] = 0x00; data[1] = 0x2A; // Number=42 大端
        data[2] = 0x01; // 在床
        data[3] = 72; // HR
        data[4] = 16; // BR
        data[5] = 0x03; // Motion
        data[6] = 0x00; // Liquid
        data[7] = 0x24; data[8] = 0x65; // Temp=9317 → 93.17℃？→ 36.65 → 用 0x0E49=3657
        data[7] = 0x0E; data[8] = 0x49; // 3657 → 36.57℃
        data[9] = (byte) 0xFF; data[10] = (byte) 0xFF; // 预留
        WeisensingPayloadParsers.VitalSign vital = WeisensingPayloadParsers.parseVitalSign(data);
        assertThat(vital).isNotNull();
        assertThat(vital.sequence()).isEqualTo(42);
        assertThat(vital.bedStatus()).isEqualTo(1); // 在床
        assertThat(vital.heartRate()).isEqualTo(72);
        assertThat(vital.breathRate()).isEqualTo(16);
        assertThat(vital.bodyMotion()).isEqualTo(3);
        assertThat(vital.liquid()).isZero();
        assertThat(vital.temperatureCelsius()).isEqualTo(36.57);
    }

    @Test
    void parseVitalSignInvalidMarkers() {
        byte[] data = new byte[11];
        data[2] = 0x00; // 离床
        data[3] = (byte) 0xFF; // HR 无效
        data[4] = (byte) 0xFF; // BR 无效
        data[7] = (byte) 0xAA; data[8] = (byte) 0xAA; // Temp 无效
        WeisensingPayloadParsers.VitalSign vital = WeisensingPayloadParsers.parseVitalSign(data);
        assertThat(vital).isNotNull();
        assertThat(vital.bedStatus()).isZero(); // 离床
        assertThat(vital.heartRate()).isNull();
        assertThat(vital.breathRate()).isNull();
        assertThat(vital.temperatureCelsius()).isNull();
    }

    @Test
    void parseVitalSignTooShortReturnsNull() {
        assertThat(WeisensingPayloadParsers.parseVitalSign(new byte[8])).isNull();
    }

    // ---------- 版本编码 ----------

    @Test
    void formatVersion() {
        // 2026-11-03 → (3<<11)|(11<<6)|26 = 6144+704+26 = 6874
        assertThat(WeisensingPayloadParsers.formatVersion(6874)).isEqualTo("2026.11.03");
    }
}
