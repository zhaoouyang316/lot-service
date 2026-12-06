package cn.iocoder.yudao.module.iot.dal.dataobject.vendor.weisensing;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 维森设备扩展信息 DO（iot_weisensing_device_info，0x01/0x02 上报留存）。
 *
 * <p>server_address/server_port 来自 0x02 心跳持续回显，用于 0x6A 改配生效的长期确认（§5.5）。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: 主档 iot_device（device_type=0 直连设备 + external_device_id=SC，IOT-18）
 * verification: WeisensingUpstreamDispatcherTest（假 mapper 验证 upsert 语义）
 */
@TableName("iot_weisensing_device_info")
@KeySequence("iot_weisensing_device_info_seq") // 非 MySQL 主键序列；MySQL 自增忽略
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WeisensingDeviceInfoDO extends TenantBaseDO {

    @TableId
    private Long id;
    /** iot_device.id（UK）。 */
    private Long deviceId;
    /** 设备 SC 编号（UK，4B 小端无符号十进制）。 */
    private String scCode;
    /** 生产日期（0x01 8B ASCII）。 */
    private String productionDate;
    /** val=(day<<11)|(month<<6)|(year-2000)。 */
    private Integer appVersion;
    private Integer bootVersion;
    private String wifiMac;
    private String bluetoothMac;
    /** 20B；全 0 = 无 4G。 */
    private String iccid;
    /** 0 WiFi / 1 4G。 */
    private Integer networkType;
    private Integer bloodPressureAuthorized;
    private Integer sleepAuthorized;
    private Integer sensorStatus;
    private Integer wifiIpMode;
    private String wifiIp;
    private String wifiNetmask;
    private String wifiGateway;
    /** 0x02 心跳携带。 */
    private String wifiSsid;
    /** 0x02 心跳回显当前指向（与 0x6A 目标不一致时后台标黄）。 */
    private String serverAddress;
    private Integer serverPort;
    /** 最近一次 0x02 心跳时间。 */
    private LocalDateTime lastHeartbeatTime;
}
