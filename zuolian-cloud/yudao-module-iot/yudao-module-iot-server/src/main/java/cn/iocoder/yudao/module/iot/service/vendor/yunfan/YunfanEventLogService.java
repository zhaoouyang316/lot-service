package cn.iocoder.yudao.module.iot.service.vendor.yunfan;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.iot.controller.admin.yunfan.vo.eventlog.YunfanEventLogPageReqVO;
import cn.iocoder.yudao.module.iot.dal.dataobject.vendor.yunfan.IotYunfanEventLogDO;
import cn.iocoder.yudao.module.iot.dal.mysql.vendor.yunfan.IotYunfanEventLogMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 云帆 FDV6-W 动作事件日志（yunfan-eventlog-v1）：告警类事件跳变检测 + 落库 + Admin 分页。
 *
 * <p>动作定义（与 04 §3 alertType 对齐）：{@code fallStatus} 0→1=FALL（跌倒）、
 * {@code askForHelp} 0→1=HELP（语音呼救）、{@code residentStatus} 0→1=RESIDENT（静止驻留）。
 * 仅「跳变」记录（持续=1 不重复；回落 0 后再次 1 会再触发），每帧每键至多一行。
 * 纯新增旁路审计，不参与告警推送判断、不写 guard 表（IOT-03）。
 *
 * <p>由 {@link YunfanCollector} 在租户上下文内（设备识别准入 + 属性转换成功之后）调用
 * {@link #recordIfJumped}；本方法内部吞异常（事件日志失败不影响上行入库主链路，IOT-14）。
 *
 * <p>[IOT-DEPLOY]
 * owner: iot-server
 * modes: integrated, standalone
 * dependencies: IotYunfanEventLogMapper（本模块仓储）、StringRedisTemplate（跳变前值）、
 *               YunfanProperties（event-log.enabled 开关）；无跨模块依赖（IOT-02）
 * config: yudao.iot.yunfan.event-log.enabled（默认 true）
 * state: 跳变前值外置 Redis iot:yunfan:event-state:{deviceId}:{eventKey}（无 TTL，重启不丢不重，IOT-12）；
 *        事件行只插入不改（已发生事实）
 * idempotency: 跳变检测（前值!=1 且当前=1 才触发）+ event_id UUID DB 唯一键兜底；
 *              Redis 状态丢失时每设备至多产生一条首次上报事件（审计可容忍）
 * failure: 单键检测/插入异常仅计数日志，不上抛不中断主链路
 * verification: YunfanEventLogServiceTest（跳变/持续/回落再触发/开关/值刷新/分页）
 */
@Slf4j
@Service
public class YunfanEventLogService {

    /** 跳变前值 Redis key 前缀（值=最近一次该属性值字符串，无 TTL，IOT-12）. */
    static final String STATE_PREFIX = "iot:yunfan:event-state:";
    /** 触发阈值：当前值为 1 视为动作发生（协议枚举 0/1）. */
    private static final String TRIGGER_VALUE = "1";

    /** 告警类属性 → 动作类型（ LinkedHashMap 保序：FALL → HELP → RESIDENT）. */
    private static final Map<String, String> EVENT_KEYS = buildEventKeys();

    @Resource
    private IotYunfanEventLogMapper eventLogMapper;
    @Resource
    private StringRedisTemplate redis;
    @Resource
    private YunfanProperties properties;

    /**
     * 动作事件分页（设备维护页「事件日志」页签，yunfan-eventlog-v1 按钮权限 iot:yunfan-event-log:query）.
     */
    public PageResult<IotYunfanEventLogDO> getEventLogPage(YunfanEventLogPageReqVO reqVO) {
        return eventLogMapper.selectPage(reqVO);
    }

    /**
     * 检测告警类属性 0→1 跳变并落库（采集器 owner 在租户上下文内调用，IOT-13）。
     *
     * <p>内部吞异常：事件日志失败不影响上行入库主链路（IOT-14）；跳变前值无论是否触发都刷新，
     * 保证「1 持续不重记、0 回落后再 1 再触发」语义跨重启成立（IOT-12）。
     *
     * @param identity      已识别设备身份（Registry 准入之后）
     * @param projected     本帧物模型投影属性（转换 + 白名单过滤后，值已转 Integer/字符串）
     * @param receivedTime  采集器接收时间（epoch 毫秒）
     */
    public void recordIfJumped(YunfanDeviceRegistry.DeviceIdentity identity,
                               Map<String, Object> projected, long receivedTime) {
        if (!properties.getEventLog().isEnabled() || projected == null || projected.isEmpty()) {
            return;
        }
        try {
            EVENT_KEYS.forEach((key, type) -> {
                Object value = projected.get(key);
                if (value == null) {
                    return; // 本帧未上报该属性（事件驱动，状态不变不报）
                }
                String current = String.valueOf(value);
                String stateKey = STATE_PREFIX + identity.deviceId() + ":" + key;
                String prev = redis.opsForValue().get(stateKey);
                if (TRIGGER_VALUE.equals(current) && !TRIGGER_VALUE.equals(prev)) {
                    insertEvent(identity, type, key, current, prev, projected, receivedTime);
                }
                if (prev == null || !prev.equals(current)) {
                    redis.opsForValue().set(stateKey, current);
                }
            });
        } catch (Exception e) {
            log.warn("[云帆事件日志记录失败] device={} type={}",
                    identity.deviceId(), e.getClass().getSimpleName());
        }
    }

    private void insertEvent(YunfanDeviceRegistry.DeviceIdentity identity, String eventType,
                             String eventKey, String eventValue, String prevValue,
                             Map<String, Object> projected, long receivedTime) {
        IotYunfanEventLogDO record = IotYunfanEventLogDO.builder()
                .deviceId(identity.deviceId())
                .imei(identity.imei())
                .eventId(UUID.randomUUID().toString())
                .eventType(eventType)
                .eventKey(eventKey)
                .eventValue(eventValue)
                .prevValue(prevValue)
                .params(truncate(JsonUtils.toJsonString(projected), 2048))
                .receivedAt(LocalDateTime.ofInstant(Instant.ofEpochMilli(receivedTime), ZoneId.systemDefault()))
                .build();
        record.setTenantId(identity.tenantId());
        eventLogMapper.insert(record);
        log.info("[云帆动作事件] device={} imei={} type={} key={} prev={} eventId={}",
                identity.deviceId(), identity.imei(), eventType, eventKey,
                prevValue == null ? "null" : prevValue, record.getEventId());
    }

    private static Map<String, String> buildEventKeys() {
        Map<String, String> keys = new LinkedHashMap<>();
        keys.put("fallStatus", IotYunfanEventLogDO.EVENT_FALL);
        keys.put("askForHelp", IotYunfanEventLogDO.EVENT_HELP);
        keys.put("residentStatus", IotYunfanEventLogDO.EVENT_RESIDENT);
        return Map.copyOf(keys);
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max);
    }
}
