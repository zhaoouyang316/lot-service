package cn.iocoder.yudao.module.iot.service.vendor.weisensing.simulator;

import cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingFrame;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingPayloadParsers;
import cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingProtocolConstants;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 维森感知设备模拟器（自测闭环工具，§14）：模拟真实设备接入 iot-server TCP 48092，
 * 覆盖上行全链路（0x01/0x02/0x04/0x07/0x0C/0x0B）+ 下行命令应答（0x61/0x62/0x6C/0x75/0x6A/0x6B/0x7C）
 * + OTA 全流程（0x0B→0x66→逐包 0x0A→0x68→重启重连新版本→VERIFIED 闭环）。
 *
 * <p>复用 main 协议层（CRC/常量/帧模型），保证编码口径与服务器一致；纯 JDK Socket 阻塞 IO，
 * 不依赖 Netty/Spring，可在 IDEA 中直接运行 main。
 *
 * <p>典型用法（先在管理后台「维森设备」录入同 SC 设备，再启动模拟器）：
 * <pre>
 * # 常规在线：体征 5s/心跳 30s/在离床随机 + 呼叫一次
 * java ...WeisensingSimulator --host 127.0.0.1 --port 48092 --sc 1234567890 --minutes 10
 *
 * # OTA 全流程：8s 稳定后发 0x0B，收齐固件后断线重连带新版本（触发 VERIFIED）
 * java ...WeisensingSimulator --sc 1234567890 --scenario ota --upgrade-to 10051
 * </pre>
 *
 * <p>验收观察点：iot-server 日志（识别/宽限/命令门禁/OTA 状态机）、iot_weisensing_device_info
 * 上报留存、guard-ws 实时推送、command_log/ota_session 表状态流转。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: 仅协议层常量/CRC/帧模型（test 目录工具，不参与生产打包）
 * state: 进程内存（SC/版本/OTA 进度）；断线自动重连（3s 间隔，模拟设备网络抖动）
 * verification: 手工闭环（§14）；协议往返正确性由 WeisensingCodecTest 保证
 */
public final class WeisensingSimulator {

    private final String host;
    private final int port;
    private final long sc;
    /** 当前应用版本（OTA 完成后切到 upgradeTo，触发服务器 VERIFIED 判定）。 */
    private final AtomicInteger appVersion;
    /** OTA 完成后的目标版本（null = 不做 OTA 重启切换）。 */
    private final Integer upgradeTo;
    private final String scenario;
    private final int heartbeatPeriodSec;
    private final int vitalPeriodSec;
    private final long runUntilMillis;

    /** OTA 状态：0x66 携带的包数（未收到为 -1）。 */
    private volatile int otaPackNum = -1;
    /** 0x68 累计接收字节数（收齐即视为固件落地）。 */
    private volatile long otaReceivedBytes;

    private Socket socket;
    private DataOutputStream out;
    private final AtomicBoolean running = new AtomicBoolean(true);
    private final CountDownLatch done = new CountDownLatch(1);
    private final Random random = new Random();
    /** 上行帧计数（日志观察用）。 */
    private long sentFrames;
    /** 连接世代（重连递增）：旧 worker/OTA 触发线程检测到自己过期即退出，防线程堆积。 */
    private volatile int generation;

    private WeisensingSimulator(String[] args) {
        this.host = arg(args, "host", "127.0.0.1");
        this.port = Integer.parseInt(arg(args, "port", "48092"));
        this.sc = Long.parseLong(arg(args, "sc", "1234567890"));
        int initialVersion = Integer.parseInt(arg(args, "app-version", "9827")); // 0x2663 = 2026.11.3
        this.appVersion = new AtomicInteger(initialVersion);
        this.upgradeTo = argsValue(args, "upgrade-to") == null ? null
                : Integer.parseInt(argsValue(args, "upgrade-to"));
        this.scenario = arg(args, "scenario", "online").toLowerCase(Locale.ROOT);
        this.heartbeatPeriodSec = Integer.parseInt(arg(args, "heartbeat-period-sec", "30"));
        this.vitalPeriodSec = Integer.parseInt(arg(args, "vital-period-sec", "5"));
        long minutes = Long.parseLong(arg(args, "minutes", "10"));
        this.runUntilMillis = System.currentTimeMillis() + minutes * 60_000L;
    }

    public static void main(String[] args) throws Exception {
        WeisensingSimulator simulator = new WeisensingSimulator(args);
        System.out.printf("[SIM] 维森设备模拟器启动 sc=%d version=%s(%s) → %s:%d scenario=%s%n",
                simulator.sc, simulator.appVersion.get(),
                WeisensingPayloadParsers.formatVersion(simulator.appVersion.get()),
                simulator.host, simulator.port, simulator.scenario);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> simulator.running.set(false)));
        simulator.runLoop();
    }

    // ---------- 主循环：连接 → 上报 → 断线重连 ----------

    private void runLoop() throws InterruptedException {
        while (running.get() && System.currentTimeMillis() < runUntilMillis) {
            try {
                connectAndServe();
            } catch (IOException e) {
                System.out.printf("[SIM] 连接失败/断开：%s（3s 后重连）%n", e.getMessage());
                maybeUpgradeAfterOta();
                sleep(3000);
            }
        }
        System.out.printf("[SIM] 结束（共上行 %d 帧）%n", sentFrames);
        done.countDown();
    }

    private void connectAndServe() throws IOException {
        int myGeneration = ++generation;
        socket = new Socket(host, port);
        socket.setSoTimeout(1000); // 读线程可周期检查 running
        out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
        System.out.printf("[SIM] 已连接 %s（本地端口 %d）%n", socket.getRemoteSocketAddress(),
                socket.getLocalPort());

        // 连接即上报设备信息（识别 + 版本观测入口）
        sendDeviceInfo();

        // OTA 场景：稳定 8s 后主动请求升级（仅 WiFi 网络 0x00；仅当前世代触发）
        if ("ota".equals(scenario)) {
            new Thread(() -> {
                sleep(8000);
                if (running.get() && generation == myGeneration) {
                    System.out.println("[SIM][OTA] 发送 0x0B 主动请求升级（网络=WiFi）");
                    send(WeisensingProtocolConstants.CMD_OTA_REQUEST_UPGRADE, new byte[]{0x00});
                }
            }, "sim-ota-trigger").start();
        }

        // 调度线程：心跳 + 体征 + 在离床（随世代退出）
        Thread worker = new Thread(() -> scheduleUplinks(myGeneration), "sim-uplink");
        worker.setDaemon(true);
        worker.start();

        // 读线程：下行命令/OTA 数据（阻塞至断开）
        readServerFrames();

        closeQuietly();
        maybeUpgradeAfterOta();
    }
    
    /** OTA 固件收齐后的「重启」：切换版本 → 下次重连上报新 0x01 → 服务器 VERIFIED（§6.6）。 */
    private void maybeUpgradeAfterOta() {
        if (otaReceivedBytes > 0 && upgradeTo != null && appVersion.get() != upgradeTo) {
            appVersion.set(upgradeTo);
            System.out.printf("[SIM][OTA] 固件写入完成（%dB），模拟重启后版本=%s(%s)%n",
                    otaReceivedBytes, upgradeTo, WeisensingPayloadParsers.formatVersion(upgradeTo));
            otaReceivedBytes = 0;
            sleep(2000);
        }
    }

    /** 周期上行：心跳/体征/在离床 + 随机一次呼叫（世代变化即退出，防重连后旧线程堆积）。 */
    private void scheduleUplinks(int myGeneration) {
        long nextHeartbeat = 0;
        long nextVital = System.currentTimeMillis() + 2000;
        boolean bedState = true;
        boolean calledOnce = false;
        while (running.get() && generation == myGeneration
                && System.currentTimeMillis() < runUntilMillis) {
            long now = System.currentTimeMillis();
            try {
                if (now >= nextHeartbeat) {
                    sendHeartbeat();
                    nextHeartbeat = now + heartbeatPeriodSec * 1000L;
                }
                if (now >= nextVital) {
                    sendVitalSign();
                    // 在离床状态低概率跳变（触发 0x07 + 告警判定链）
                    if (random.nextInt(20) == 0) {
                        bedState = !bedState;
                        sendBedState(bedState);
                        System.out.printf("[SIM] 在离床状态变化 → %s%n", bedState ? "在床" : "离床");
                    }
                    nextVital = now + vitalPeriodSec * 1000L;
                }
                if (!calledOnce && now > runUntilMillis - 60_000L * 5 && random.nextInt(60) == 0) {
                    calledOnce = true;
                    System.out.println("[SIM] 触发一次呼叫告警 0x0C");
                    send(WeisensingProtocolConstants.CMD_CALL, new byte[]{0x01});
                }
            } catch (Exception e) {
                System.out.printf("[SIM] 上行发送失败：%s%n", e.getMessage());
                return; // 连接已断：等主循环重连
            }
            sleep(500);
        }
    }

    // ---------- 下行帧读取（同步搜索状态机） ----------

    private void readServerFrames() throws IOException {
        DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        while (running.get()) {
            int b;
            try {
                b = in.read();
            } catch (java.net.SocketTimeoutException e) {
                continue; // 周期检查 running
            }
            if (b < 0) {
                System.out.println("[SIM] 服务器关闭连接");
                return;
            }
            if (b != WeisensingProtocolConstants.SYNC_BYTE_LOW) {
                continue; // 噪声
            }
            if (in.read() != WeisensingProtocolConstants.SYNC_BYTE_HIGH) {
                continue;
            }
            long frameSc = Integer.toUnsignedLong(in.readInt()); // SC 大端
            long frameTime = Integer.toUnsignedLong(in.readInt()); // TIME 大端
            int len = in.readShort() & 0xFFFF; // LEN 大端
            if (len < WeisensingProtocolConstants.LEN_MIN || len > WeisensingProtocolConstants.LEN_MAX) {
                System.out.printf("[SIM] LEN 非法 %d，丢弃%n", len);
                continue;
            }
            byte[] body = new byte[len - 2]; // CMD + DATA
            in.readFully(body);
            int crc = in.readShort() & 0xFFFF;
            byte[] crcPayload = new byte[body.length];
            crcPayload[0] = body[0];
            System.arraycopy(body, 1, crcPayload, 1, body.length - 1);
            if (crc != cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingCrc16Usb
                    .compute(crcPayload)) {
                System.out.printf("[SIM] CRC 失败 cmd=0x%02X，丢弃%n", body[0] & 0xFF);
                continue;
            }
            byte[] data = new byte[body.length - 1];
            System.arraycopy(body, 1, data, 0, data.length);
            handleServerFrame(new WeisensingFrame(frameSc, frameTime, body[0] & 0xFF, data));
        }
    }

    // ---------- 下行命令处理（§4.3 命令矩阵） ----------

    private void handleServerFrame(WeisensingFrame frame) {
        int cmd = frame.cmd() & 0xFF;
        switch (cmd) {
            case 0x61 -> { // 查询设备信息 → 回 0x01
                System.out.println("[SIM] 收 0x61 查询设备信息 → 回 0x01");
                sendDeviceInfo();
            }
            case 0x62 -> { // 查询设备状态 → 回 0x02
                System.out.println("[SIM] 收 0x62 查询状态 → 回 0x02");
                sendHeartbeat();
            }
            case 0x6C -> { // 查询在离床 → 回 0x07
                System.out.println("[SIM] 收 0x6C 查询在离床 → 回 0x07");
                sendBedState(true);
            }
            case 0x75 -> { // 远程重启 → 回 0x08 后断开（主循环重连）
                System.out.println("[SIM] 收 0x75 远程重启 → 回 0x08 并重启");
                send(WeisensingProtocolConstants.CMD_REBOOT_ACK, new byte[0]);
                sleep(1500);
                closeQuietly();
            }
            case 0x66 -> { // OTA 升级请求：PackNum 4B 大端
                otaPackNum = frame.data().length >= 4
                        ? ByteBuffer.wrap(frame.data(), 0, 4).getInt() : -1;
                System.out.printf("[SIM][OTA] 收 0x66 升级请求 PackNum=%d → 开始逐包请求%n", otaPackNum);
                requestOtaPack(0);
            }
            case 0x68 -> { // OTA 数据包：包号 4B 大端 + 数据
                if (frame.data().length < 4) {
                    return;
                }
                int packId = ByteBuffer.wrap(frame.data(), 0, 4).getInt();
                int bytes = frame.data().length - 4;
                otaReceivedBytes += Math.max(bytes, 0);
                if (packId + 1 < otaPackNum) {
                    requestOtaPack(packId + 1);
                } else {
                    System.out.printf("[SIM][OTA] 末包 %d/%d 收齐，累计 %dB%n",
                            packId + 1, otaPackNum, otaReceivedBytes);
                    closeQuietly(); // 触发「重启」路径：主循环切版本重连
                }
            }
            case 0x6A -> { // 配置服务器 → 回 0x10（回显应答）
                System.out.printf("[SIM] 收 0x6A 配置服务器 → 回 0x10：%s%n", preview(frame.data()));
                send(WeisensingProtocolConstants.CMD_ACK_SERVER_ADDR, frame.data());
            }
            case 0x6B -> { // 配置 WiFi → 回 0x11
                System.out.println("[SIM] 收 0x6B 配置 WiFi → 回 0x11（断连按协议预期）");
                send(WeisensingProtocolConstants.CMD_ACK_WIFI, frame.data());
            }
            case 0x7C -> { // 设置 IP 模式 → 回 0x18
                System.out.println("[SIM] 收 0x7C 设置 IP 模式 → 回 0x18");
                send(WeisensingProtocolConstants.CMD_ACK_IP_MODE, frame.data());
            }
            case 0x64 -> System.out.println("[SIM] 收 0x64 时间同步（单向无需应答）");
            case 0x63 -> System.out.println("[SIM] 收 0x63 清除呼叫");
            case 0x65 -> System.out.println("[SIM] 收 0x65 清除 SOS");
            case 0x67, 0x71, 0x72 ->
                    System.out.printf("[SIM] 收服务器 ACK 0x%02X（上行已被识别处理）%n", cmd);
            default -> System.out.printf("[SIM] 收未知命令 0x%02X data=%s%n", cmd, preview(frame.data()));
        }
    }

    private void requestOtaPack(int packId) {
        byte[] data = new byte[5];
        ByteBuffer.wrap(data).putInt(packId).put((byte) 0); // 包号 4B 大端 + 状态 1B 恒 0
        send(WeisensingProtocolConstants.CMD_OTA_REQUEST_PACK, data);
        if (packId % 20 == 0) {
            System.out.printf("[SIM][OTA] 请求包 %d/%d（累计 %dB）%n", packId, otaPackNum, otaReceivedBytes);
        }
    }

    // ---------- 上行 DATA 构造（§4.4 布局对齐 WeisensingPayloadParsers） ----------

    /** 0x01 设备信息：SC(4LE)+生产日期(8)+AppVer(2LE)+WiFiMac(18含\0)+BTMac(18含\0)+BootVer(2LE)+ICCID(20)+5×1B+IP段。 */
    private void sendDeviceInfo() {
        // 数值字段全部小端（与 WeisensingPayloadParsers 对齐）：ByteBuffer 默认 BE，必须显式 order(LE)，
        // 否则 AppVer/BootVer 落库字节序翻转（OTA VERIFIED 比对会失败）
        ByteBuffer buf = ByteBuffer.allocate(160).order(ByteOrder.LITTLE_ENDIAN);
        buf.putInt((int) sc);
        buf.put("20260101".getBytes(StandardCharsets.US_ASCII)); // 生产日期
        buf.putShort((short) appVersion.get());
        putMac(buf, "44:33:22:11:00:FF");
        putMac(buf, "44:33:22:11:00:EE");
        buf.putShort((short) 8225); // BootVer
        putFixed(buf, "89860000000000000000", 20); // ICCID
        buf.put((byte) 0); // 网络：WiFi
        buf.put((byte) 1); // 血压授权
        buf.put((byte) 1); // 睡眠授权
        buf.put((byte) 0); // 传感器状态
        buf.put((byte) 0); // IP 模式：DHCP
        putZ(buf, "192.168.11.50");
        putZ(buf, "255.255.255.0");
        putZ(buf, "192.168.11.1");
        byte[] data = new byte[buf.position()];
        buf.flip();
        buf.get(data);
        send(WeisensingProtocolConstants.CMD_DEVICE_INFO, data);
        System.out.printf("[SIM] 发 0x01 设备信息 appVersion=%s(%s)%n",
                appVersion.get(), WeisensingPayloadParsers.formatVersion(appVersion.get()));
    }

    /** 0x02 心跳：AppVer(2LE)';'BootVer(2LE)';'SSID\0';'密码\0';'Mac(18)';'服务器\0';'端口(2BE)';'BTMac(18)+ICCID(20)+4×1B。 */
    private void sendHeartbeat() {
        ByteBuffer buf = ByteBuffer.allocate(160);
        // AppVer/BootVer 小端、PORT 大端（§4.4 混合字节序）：BE buffer 内翻转写 LE 字段
        buf.putShort(Short.reverseBytes((short) appVersion.get()));
        buf.put((byte) ';');
        buf.putShort(Short.reverseBytes((short) 8225));
        buf.put((byte) ';');
        putZ(buf, "SIM-HOME");
        buf.put((byte) ';');
        putZ(buf, "sim-password");
        buf.put((byte) ';');
        putMac(buf, "44:33:22:11:00:FF");
        buf.put((byte) ';');
        putZ(buf, host);
        buf.put((byte) ';');
        buf.putShort((short) port); // 大端
        buf.put((byte) ';');
        putMac(buf, "44:33:22:11:00:EE");
        putFixed(buf, "89860000000000000000", 20);
        buf.put((byte) 0); // 网络
        buf.put((byte) 1);
        buf.put((byte) 1);
        buf.put((byte) 0);
        byte[] data = new byte[buf.position()];
        buf.flip();
        buf.get(data);
        send(WeisensingProtocolConstants.CMD_HEARTBEAT, data);
    }

    /** 0x04 体征（11B）：Number(2BE)+IsBed+HR+BR+Motion+Liquid+Temp×100(2BE)+预留2B。 */
    private void sendVitalSign() {
        int sequence = (int) (System.currentTimeMillis() / 1000) & 0xFFFF;
        int hr = 62 + random.nextInt(18);
        int br = 14 + random.nextInt(7);
        int temp100 = 3600 + random.nextInt(80);
        ByteBuffer buf = ByteBuffer.allocate(11);
        buf.putShort((short) sequence);
        buf.put((byte) 1); // 在床
        buf.put((byte) hr);
        buf.put((byte) br);
        buf.put((byte) random.nextInt(3)); // 体动
        buf.put((byte) 0); // 液体
        buf.putShort((short) temp100);
        buf.put((byte) 0xFF);
        buf.put((byte) 0xFF);
        send(WeisensingProtocolConstants.CMD_VITAL_SIGN, buf.array());
    }

    /** 0x07 在离床：1B（0/1）。 */
    private void sendBedState(boolean inBed) {
        send(WeisensingProtocolConstants.CMD_BED_STATE, new byte[]{(byte) (inBed ? 1 : 0)});
    }

    // ---------- 帧发送（与 WeisensingFrameEncoder 同构：SC/TIME/LEN/CRC 全大端，真机 2026-11-13 定案） ----------

    private void send(int cmd, byte[] data) {
        try {
            synchronized (this) {
                if (out == null) {
                    return;
                }
                byte[] payload = new byte[1 + data.length];
                payload[0] = (byte) cmd;
                System.arraycopy(data, 0, payload, 1, data.length);
                int len = payload.length + 2;
                out.writeByte(WeisensingProtocolConstants.SYNC_BYTE_LOW);
                out.writeByte(WeisensingProtocolConstants.SYNC_BYTE_HIGH);
                out.writeInt((int) sc); // SC 大端（真机 2026-11-13 定案）
                out.writeInt((int) (System.currentTimeMillis() / 1000)); // TIME 大端
                out.writeShort(len); // LEN 大端
                out.write(payload);
                out.writeShort(cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol.WeisensingCrc16Usb
                        .compute(payload));
                out.flush();
                sentFrames++;
            }
        } catch (IOException e) {
            System.out.printf("[SIM] 发送失败 cmd=0x%02X：%s%n", cmd, e.getMessage());
        }
    }

    // ---------- 小工具 ----------

    private static void putMac(ByteBuffer buf, String mac) {
        byte[] raw = mac.getBytes(StandardCharsets.US_ASCII);
        buf.put(raw);
        for (int i = raw.length; i < 18; i++) {
            buf.put((byte) 0); // 补足 18B 含 \0
        }
    }

    private static void putFixed(ByteBuffer buf, String value, int length) {
        byte[] raw = value.getBytes(StandardCharsets.US_ASCII);
        buf.put(raw, 0, Math.min(raw.length, length));
        for (int i = raw.length; i < length; i++) {
            buf.put((byte) '0');
        }
    }

    private static void putZ(ByteBuffer buf, String value) {
        buf.put(value.getBytes(StandardCharsets.US_ASCII));
        buf.put((byte) 0);
    }

    private static String preview(byte[] data) {
        return data == null || data.length == 0 ? "(空)"
                : HexFormat.of().formatHex(data, 0, Math.min(data.length, 24)) + (data.length > 24 ? "…" : "");
    }

    private void closeQuietly() {
        synchronized (this) {
            try {
                if (socket != null && !socket.isClosed()) {
                    socket.close();
                }
            } catch (IOException ignored) {
            }
            out = null;
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String arg(String[] args, String name, String defaultValue) {
        String value = argsValue(args, name);
        return value == null ? defaultValue : value;
    }

    private static String argsValue(String[] args, String name) {
        for (int i = 0; i < args.length - 1; i++) {
            if (("--" + name).equals(args[i])) {
                return args[i + 1];
            }
        }
        return null;
    }
}
