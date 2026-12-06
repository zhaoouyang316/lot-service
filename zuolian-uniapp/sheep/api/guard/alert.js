import request from '@/sheep/request';

// 跌倒告警记录（guard_fall_alert，App 会员侧只读 + 标记已读）：
// 后端 AppGuardFallAlertController（阶段 6 已实现，member-scoped，身份取安全框架登录态）。
async function call(url, method = 'GET', data = {}) {
  const result = await request({
    url: '/guard/fall-alert' + url, method, data,
    custom: { auth: true, showLoading: false, showError: false },
  });
  if (!result || result.code !== 0) throw new Error(result?.msg || '告警数据暂不可用');
  return result.data;
}

export default {
  page: (pageNo = 1, pageSize = 20) => call('/page', 'GET', { pageNo, pageSize }),
  get: (id) => call('/get', 'GET', { id }),
  markRead: (id) => call('/mark-read', 'POST', { id }),
};
