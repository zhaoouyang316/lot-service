import request from '@/sheep/request';

// Reuse member token, tenant and refresh behavior; never call supplier/admin APIs.
// base: 2026-11-05 two-step bind flow adds the /guard/subject endpoints (07 design).
async function call(url, method = 'GET', data = {}, header = {}, base = '/guard/device', timeout = 30000) {
  const result = await request({
    url: base + url, method, data, header, timeout,
    custom: { auth: true, showLoading: false, showError: false },
  });
  if (!result || result.code !== 0) throw new Error(result?.msg || '设备数据暂不可用');
  return result.data;
}

export default {
  page: (pageNo = 1, pageSize = 100) => call('/page', 'GET', { pageNo, pageSize }),
  // Two-step bind flow (07 design): step-1 on /guard/device, step-2 trio on /guard/subject.
  // 2026-11-06 bind step-1 sends the label serial (letters allowed); the platform id is echoed back.
  bind: (deviceId) => call('/bind', 'POST', { deviceId: String(deviceId).trim() }),
  createSubject: (name) => call('/create', 'POST', { name }, {}, '/guard/subject'),
  mySubjectList: () => call('/my-list', 'GET', {}, {}, '/guard/subject'),
  bindSubjectDevice: (deviceId, subjectId) => call('/bind-device', 'POST', { deviceId: Number(deviceId), subjectId }, {}, '/guard/subject'),
  // 2026-11-17 self-service hub binding (user rule: hub 可后补、不强制)：sends the printed serial
  // (letters allowed) or the numeric platform id — server resolves SN-first; owner-only, same
  // 1v1 + cascade write path as the admin update-hub endpoint.
  bindSubjectHub: (subjectId, hubDeviceId) => call('/bind-hub', 'POST',
    { subjectId, hubDeviceId: String(hubDeviceId).trim() }, {}, '/guard/subject'),
  ticket: (deviceId) => call('/realtime-ticket', 'POST', { deviceId }),
  // 2026-11-07 home multi-device subscribe (07 design): one ticket for all visible devices, server caps at 20.
  tickets: (deviceIds) => call('/realtime-ticket', 'POST', { deviceIds: (deviceIds || []).map(Number) }),
  get: (deviceId) => call('/get', 'GET', { deviceId }),
  realtime: (deviceId) => call('/realtime/get', 'GET', { deviceId }),
  // 2026-12-02 主控详情子设备管理（用户规则）：列表只读；解绑仅守护对象 owner。
  // 绑定新子设备复用既有 bind + bindSubjectDevice 两步链（subjectId 预选）。
  hubSubDevices: (deviceId) => call('/hub-sub-devices', 'GET', { deviceId }),
  hubUnbind: (deviceId) => call('/hub-unbind', 'POST', { deviceId: Number(deviceId) }),
  start: (deviceId, requestId, replaceSessionId) => call(
    '/quick-check/start', 'POST', replaceSessionId ? { deviceId, replaceSessionId } : { deviceId },
    // Starting may first stop an old exact-report task; allow both supplier calls to finish.
    { 'X-Request-Id': requestId }, '/guard/device', 60000,
  ),
  status: (sessionId) => call('/quick-check/status', 'GET', { sessionId }),
  report: (sessionId) => call('/quick-check/report/get', 'GET', { sessionId }),
  stop: (sessionId, version) => call('/quick-check/stop', 'POST', { sessionId, version }),
  retry: (sessionId, version) => call('/quick-check/report/retry', 'POST', { sessionId, version }),
  history: (deviceId, pageNo = 1, pageSize = 20, reportOnly = false) =>
    call('/quick-check/page', 'GET', { deviceId, pageNo, pageSize, reportOnly }),
};
