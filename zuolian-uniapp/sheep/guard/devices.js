import DeviceApi from '@/sheep/api/guard/device';

// Real authorized device data is the default. An explicit false is for design previews only.
// A failed request never falls back to sample health values.
export const deviceApiEnabled = import.meta.env.SHOPRO_GUARD_DEVICE_API !== 'false';
export { DeviceApi };
export function formatDeviceTime(value) {
  if (!value) return '暂无上报';
  const date = new Date(Number(value));
  if (Number.isNaN(date.getTime())) return '暂无上报';
  return `${date.getMonth() + 1}/${date.getDate()} ${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`;
}
// Home metric-cell formatters: the big slot shows clock time, the unit slot shows freshness.
// Clock skew (a future timestamp) renders as "刚刚" instead of a negative age.
export function clockDeviceTime(value) {
  const date = parseDeviceTime(value);
  if (!date) return '—';
  return `${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`;
}
export function relativeDeviceTime(value, now = Date.now()) {
  const date = parseDeviceTime(value);
  if (!date) return '';
  const seconds = Math.floor((now - date.getTime()) / 1000);
  if (seconds < 60) return '刚刚';
  if (seconds < 3600) return `${Math.floor(seconds / 60)}分钟前`;
  if (seconds < 86400) return `${Math.floor(seconds / 3600)}小时前`;
  const yesterday = new Date(now - 86400000);
  if (date.toDateString() === yesterday.toDateString()) return '昨天';
  return `${date.getMonth() + 1}/${date.getDate()}`;
}
function parseDeviceTime(value) {
  if (value == null || value === '') return null;
  const num = Number(value);
  const date = Number.isFinite(num) ? new Date(num) : new Date(value);
  return Number.isNaN(date.getTime()) ? null : date;
}
// K4: the per-template field set lives in the IoT thing-model enum (one place, backend);
// this map only carries the display icon/label for each template key. Unknown or missing
// keys render the generic card (device name + online state only).
const displayTemplates = {
  SMART_SLEEP_MONITOR: { icon: 'bed', label: '智能睡测仪' },
  HEALTH_ASSESSMENT_PAD: { icon: 'pad', label: '健康评估垫' },
  // 2026-11-24 云帆 FDV6-W（小程序展示设计 02）：图标暂用 device 兜底（设计已拍板），后续补 radar。
  FALL_DETECTOR_FDV6W: { icon: 'device', label: '云帆跌倒雷达' },
};
// 云帆模板标识（与后端 IotGuardDeviceApiImpl.templateKey 云帆分支同值，识别单一事实源在后端模板枚举）。
export const YUNFAN_TEMPLATE_KEY = 'FALL_DETECTOR_FDV6W';
export function mapDevice(raw, grant = {}) {
  if (!raw) return null;
  const types = ['直连设备', '网关子设备', '网关', '三方设备'];
  const display = displayTemplates[raw.templateKey] || null;
  const states = { 0: '未激活', 1: '在线', 2: '离线' };
  const metrics = raw.metrics || {};
  const timestamps = Object.values(metrics).map((m) => Number(m.observedAt)).filter((n) => Number.isFinite(n) && n > 0);
  const isYunfan = raw.templateKey === YUNFAN_TEMPLATE_KEY;
  return {
    id: String(raw.deviceId), name: raw.name, subjectId: grant.subjectId || raw.subjectId || null,
    subject: grant.subjectName || raw.subjectName || '未分配',
    room: display ? display.label : (types[raw.deviceType] || '设备'),
    icon: display ? display.icon : 'device', templateKey: raw.templateKey || null,
    // 2026-12-02 更换 WiFi 入口识别：protocolType=weisensing 走 BLE 配网页 replace 模式；
    // serial（后端 externalDeviceId，维森即 10 位机身 SN）用于配网页「本机」匹配。
    // detail 接口同日起返回 protocolType/serial（此前仅 bind 返回），serialNo 兜底兼容。
    protocolType: raw.protocolType || null, serial: raw.serial || raw.serialNo || null,
    // 2026-12-02 维森展示补全 + 主控详情分流（用户规则）：
    // isWeisensing 驱动体征扩展行（在离床/体温/尿湿）、快检提示隐藏与实时帧格式分支；
    // hubDeviceId/isHub 驱动「留言→主控详情」与主控子设备管理；hubPeerId 供主控「聊天」直开影子会话。
    isWeisensing: raw.protocolType === 'weisensing',
    isBed: raw.protocolType === 'weisensing' ? (metrics.isBed?.value ?? null) : null,
    liquid: raw.protocolType === 'weisensing' ? (metrics.liquid?.value ?? null) : null,
    temperature: raw.protocolType === 'weisensing' ? (metrics.temperature?.value ?? null) : null,
    hubDeviceId: raw.hubDeviceId != null ? String(raw.hubDeviceId) : null,
    isHub: raw.isHub === true,
    hubPeerId: raw.hubPeerId != null ? String(raw.hubPeerId) : null,
    vendor: isYunfan ? '云帆瑞达' : '设备接入', source: raw.deviceType === 3 ? '三方' : '平台',
    topology: types[raw.deviceType] || '未知类型', connection: types[raw.deviceType] || '未知',
    online: raw.state === 1, stateText: states[raw.state] || '状态未知', quick: raw.quickCheckSupported === true,
    heart: metrics.heartRate?.value ?? null, breath: metrics.breathRate?.value ?? null,
    movement: metrics.bodyMontion?.value ?? null, progress: metrics.progress?.value ?? null,
    // 云帆上报字段集（9 字段，B1 后 metrics 按模板放行；值来自 Redis 最新值，枚举 0/1/2）
    isYunfan,
    activity: isYunfan ? (metrics.movementSigns?.value ?? null) : null,
    presence: isYunfan ? (metrics.someoneExists?.value ?? null) : null,
    motion: isYunfan ? (metrics.motionStatus?.value ?? null) : null,
    heartOk: isYunfan ? (metrics.heartBeat?.value ?? null) : null,
    fall: isYunfan ? (metrics.fallStatus?.value ?? null) : null,
    resident: isYunfan ? (metrics.residentStatus?.value ?? null) : null,
    help: isYunfan ? (metrics.askForHelp?.value ?? null) : null,
    fallPosition: isYunfan ? (metrics.fallPosition?.value ?? null) : null,
    metrics, updated: formatDeviceTime(timestamps.length ? Math.max(...timestamps) : null),
    updatedAt: timestamps.length ? Math.max(...timestamps) : null,
    gatewayId: raw.gatewayId ? String(raw.gatewayId) : null, monitoring: raw.monitoring || {},
  };
}

// ---------- 云帆状态翻译（首页/列表/详情共用，设计稿 02 §3 映射表） ----------

/** 有人/无人 × 运动状态 组合文案；值缺失显示 —。 */
export function yunfanPresenceText(device) {
  if (!device) return '—';
  const presence = device.presence;
  if (presence === 1) {
    const motion = device.motion;
    if (motion === 2) return '有人 · 活跃';
    if (motion === 1) return '有人 · 静止';
    if (motion === 0) return '有人';
    return '有人';
  }
  if (presence === 0) return '无人';
  return '—';
}
/** 云帆告警等级：fall/help 红色同优先（fall 先），resident 橙，无告警 null。 */
export function yunfanAlertLevel(device) {
  if (!device) return null;
  if (Number(device.fall) === 1) return 'fall';
  if (Number(device.help) === 1) return 'help';
  if (Number(device.resident) === 1) return 'resident';
  return null;
}
/** 告警文案（多告警拼接：跌倒优先）。 */
export function yunfanAlertText(device) {
  const parts = [];
  if (Number(device?.fall) === 1) parts.push('跌倒告警');
  if (Number(device?.help) === 1) parts.push('呼救');
  if (Number(device?.resident) === 1) parts.push('驻留提醒');
  return parts.length ? parts.join(' · ') : '';
}
/** 云帆设备是否有任何上报数据（首页 rebuildSubjects / 空态判定用；同时看顶层字段与 metrics，覆盖实时合并后的设备）。 */
export function yunfanHasData(device) {
  if (!device) return false;
  if (['activity', 'presence', 'motion', 'fall', 'resident', 'help', 'heartOk'].some(
    (k) => device[k] !== null && device[k] !== undefined,
  )) return true;
  const metrics = device.metrics || {};
  return ['movementSigns', 'someoneExists', 'motionStatus', 'fallStatus', 'residentStatus', 'askForHelp', 'heartBeat']
    .some((k) => metrics[k]?.value !== null && metrics[k]?.value !== undefined);
}
export async function loadDevices() {
  const all = []; let pageNo = 1; let total = 0;
  do {
    const response = await DeviceApi.page(pageNo++, 100);
    total = Number(response.total) || 0;
    for (const grant of response.list || []) {
      const device = mapDevice(grant.device, grant);
      if (device) all.push(device);
    }
    if (!response.list?.length) break;
  } while ((pageNo - 1) * 100 < total && pageNo <= 100);
  return all;
}
export const quickCheckLabels = {
  STARTING: '正在启动', START_UNKNOWN: '启动结果待核实', WAITING_NOTICE: '检测中，等待报告通知',
  NOTICE_RECEIVED: '已收到报告通知', FETCHING: '正在获取报告', FETCH_RETRY: '报告生成中，稍后重试',
  REPORT_READY: '报告已就绪', FETCH_FAILED: '报告获取失败', STOPPED: '已结束监测',
  RECONCILIATION_REQUIRED: '停止结果待核实',
};
