package cn.iocoder.yudao.module.iot.service.vendor.weisensing.protocol;

/**
 * 维森感知私有 TCP 协议常量（帧结构 / 命令码 / 限界）。
 *
 * <p>帧结构（§4.1，SC/TIME 字节序按真机 2026-11-13 实测定案：大端）：
 * {@code A8 8A | SC(4B 大端) | TIME(4B 大端 Unix 秒) | LEN(2B 大端) | CMD(1B) | DATA | CRC(2B 大端)}；
 * LEN = CMD + DATA + CRC 字节数；整帧长度 = 12 + LEN；CRC-16/USB（MODBUS 反射 + xorout 0xFFFF）覆盖 CMD + DATA。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: 无（纯常量，协议层与 Netty 解耦）
 * verification: WeisensingCrc16UsbTest / WeisensingCodecTest
 */
public final class WeisensingProtocolConstants {

    private WeisensingProtocolConstants() {
    }

    // ---------- 模块标识 ----------

    /** 消息总线 serverId（IotDeviceMessage.serverId，§5.3；非协议字节，仅用于业务链路标识）。 */
    public static final String SERVER_ID = "weisensing-tcp";

    // ---------- 帧结构 ----------

    /** 同步字 A8 8A（线上字节序：低地址 A8，高地址 8A）。 */
    public static final int SYNC_BYTE_LOW = 0xA8;
    public static final int SYNC_BYTE_HIGH = 0x8A;
    /** 帧头字节数：SYNC(2) + SC(4) + TIME(4) + LEN(2)。 */
    public static final int HEADER_BYTES = 12;
    /** LEN 最小值：CMD(1) + CRC(2)，即空 DATA 帧。 */
    public static final int LEN_MIN = 3;
    /**
     * LEN 合法上限（§4.5）。
     *
     * <p>按 0x68 OTA 大帧推导：1 + 4 + 2019 + 2 = 2026（厂商实测包 2019B，Q8），留余量取 4096。
     * 注意不得按协议正文「最大 160」推导为 2048——会拒绝所有 OTA 数据帧。
     */
    public static final int LEN_MAX = 4096;

    // ---------- 上行命令（设备 → 服务器） ----------

    public static final byte CMD_DEVICE_INFO = 0x01;        // 设备基本信息
    public static final byte CMD_HEARTBEAT = 0x02;          // 状态心跳（含 server_address 回显）
    public static final byte CMD_TIME_SYNC_REQ = 0x03;      // 时间同步请求（空，服务器回 0x64）
    public static final byte CMD_VITAL_SIGN = 0x04;         // 实时体征（在床 5s/包，Q5 已确认）
    public static final byte CMD_BED_STATE = 0x07;          // 在离床状态（1B，仅 0/1）
    public static final byte CMD_REBOOT_ACK = 0x08;         // 重启响应（空）
    public static final byte CMD_OTA_REQUEST_PACK = 0x0A;   // 请求固件包（包号 4B 大端 + 状态 1B 恒 0）
    public static final byte CMD_OTA_REQUEST_UPGRADE = 0x0B;// 主动请求升级（网络状态 1B：00 WiFi/01 4G）
    public static final byte CMD_CALL = 0x0C;               // 呼叫（1B 恒 01）
    public static final byte CMD_SOS = 0x0F;                // SOS（1B 恒 01）
    public static final byte CMD_ACK_SERVER_ADDR = 0x10;    // 配置目的地应答（0x6A 回显）
    public static final byte CMD_ACK_WIFI = 0x11;           // 配置 WiFi 应答（0x6B 回显）
    public static final byte CMD_ACK_IP_MODE = 0x18;        // 设置 IP 模式应答（0x7C 回显）

    // ---------- 下行命令（服务器 → 设备） ----------

    public static final byte CMD_QUERY_DEVICE_INFO = 0x61;  // 获取设备基本信息（设备回 0x01）
    public static final byte CMD_QUERY_STATE = 0x62;        // 获取设备状态（设备回 0x02）
    public static final byte CMD_CLEAR_CALL = 0x63;         // 清除呼叫
    public static final byte CMD_TIME_SYNC = 0x64;          // 时间同步（年月日时分秒 ASCII 各 2B 共 14B）
    public static final byte CMD_CLEAR_SOS = 0x65;          // 清除 SOS
    public static final byte CMD_OTA_START = 0x66;          // 升级固件请求（PackNum 4B 大端）
    public static final byte CMD_ACK_VITAL = 0x67;          // 体征确认
    public static final byte CMD_OTA_DATA = 0x68;           // 升级数据包（包编号 4B 大端 + 数据 ≤ pack_size）
    public static final byte CMD_SET_SERVER_ADDR = 0x6A;    // 配置目的地服务器/端口（改地址核心）
    public static final byte CMD_SET_WIFI = 0x6B;           // 配置 WiFi
    public static final byte CMD_QUERY_BED_STATE = 0x6C;    // 获取在离床（设备回 0x07）
    public static final byte CMD_ACK_HEARTBEAT = 0x71;      // 心跳确认
    public static final byte CMD_ACK_BED_STATE = 0x72;      // 在离床确认
    public static final byte CMD_REBOOT = 0x75;             // 远程重启（设备回 0x08 后重启）
    public static final byte CMD_SET_IP_MODE = 0x7C;        // 设置 WiFi IP 模式

    // ---------- OTA ----------

    /** 每包 DATA 字节数默认值（厂商实测 2019，§12-Q8；firmware.pack_size 可配置，会话开始后不可变）。 */
    public static final int OTA_PACK_SIZE_DEFAULT = 2019;

    /** 0x02 心跳 / 0x01 设备信息中分隔符常量。 */
    public static final byte SEPARATOR = ';';
    public static final byte NUL = 0x00;
}
