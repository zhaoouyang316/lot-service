import request from '@/sheep/request';

// 2026-11-23 微信硬件 VOIP（设备直连安卓 WMPF）：guard 域语音通话接口封装。
// 设计稿：Obsidian 需求文档/小享守护/IM/小程序对接语音通话/02_接口交互时序图.md §7。
// 呼叫动作本身由 VOIP 插件直连微信完成；这里只做预检、上报、授权与记录查询。
async function call(url, method = 'GET', data = {}, header = {}, base = '/guard/voip', timeout = 30000) {
  const result = await request({
    url: base + url, method, data, header, timeout,
    custom: { auth: true, showLoading: false, showError: false },
  });
  if (!result || result.code !== 0) throw new Error(result?.msg || '语音通话服务暂不可用');
  return result.data;
}

export default {
  // 呼叫预检三查：{canCall, reason?, needAuth?}（NOT_BOUND/DEVICE_NOT_REGISTERED/BUSY）
  precheck: (hubDeviceId) => call('/precheck', 'GET', { hubDeviceId }),
  // 主叫发起上报：{callId}；进行中 409 对方忙
  startCall: (hubDeviceId, mediaType = 1) => call('/call', 'POST', { hubDeviceId, mediaType }),
  // 通话事件上报（幂等状态机）：ANSWERED/HANGUP/REJECTED/CANCELLED → 返回最新通话状态
  reportEvent: (callId, event) => call(`/call/${callId}/event`, 'PUT', { event }),
  // 微信授权回调自报（微信侧为权威，本表镜像）
  reportAuth: (hubDeviceId, authorized) => call('/auth', 'POST', { hubDeviceId, authorized }),
  // 我的通话记录分页：{list, total}（status 可选过滤）
  callPage: (pageNo = 1, pageSize = 20, status) =>
    call('/call/page', 'GET', status ? { pageNo, pageSize, status } : { pageNo, pageSize }),
  // 我绑定中控的 VOIP 状态：[{hubDeviceId, subjectId, name, registered, authorized, peerId}]
  deviceList: () => call('/device/list', 'GET'),
};
