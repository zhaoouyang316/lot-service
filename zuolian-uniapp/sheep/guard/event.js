// Demo-only event (求助/提醒处置) fixtures with a walkable state machine for the
// guard prototype event page. Statuses follow PRD ch.11 closed loop:
// NOTIFIED → ACKNOWLEDGED → PROCESSING → RESOLVED → FOLLOW_UP.
// Read/unread state stays in sheep/guard/messages.js so message-center badges stay in sync.
import { reactive } from 'vue';

export const eventStatusLabels = { NOTIFIED: '待家人接手', ACKNOWLEDGED: '已接手', PROCESSING: '处理中', RESOLVED: '已处理', FOLLOW_UP: '已回访' };
export const EVENT_FLOW = ['NOTIFIED', 'ACKNOWLEDGED', 'PROCESSING', 'RESOLVED', 'FOLLOW_UP'];

export const eventDefinitions = {
  sos: {
    kind: 'sos', title: '爸爸发起了求助', category: '紧急求助', time: '09:36', date: '今天',
    deviceName: '求助胸卡', deviceId: 'sample-sos', description: '爸爸按下了求助键，请及时了解情况并与家人联系。',
    level: 'L3 紧急', escalateAfter: '10 分钟',
  },
  heart: {
    kind: 'heart', title: '爸爸的心率记录提醒', category: '设备提醒', time: '09:31', date: '今天',
    deviceName: '智能睡测仪', deviceId: 'sample-bed', description: '设备上报的心率记录超出设定范围，可前往设备详情查看相关数据。',
    level: 'L2 关注', escalateAfter: null,
  },
};

export const eventState = reactive({
  sos: {
    status: 'NOTIFIED',
    notifications: [
      { name: '李女士', read: true, readAt: '09:37' },
      { name: '张伟', read: true, readAt: '09:38' },
      { name: '周姨', read: false, readAt: null },
    ],
    ackBy: null, ackAt: null, result: null, resolvedAt: null, followUpAt: null,
  },
  heart: {
    status: 'NOTIFIED',
    notifications: [
      { name: '李女士', read: true, readAt: '09:32' },
      { name: '张伟', read: false, readAt: null },
    ],
    ackBy: null, ackAt: null, result: null, resolvedAt: null, followUpAt: null,
  },
});

export function eventById(id) { return eventDefinitions[id] ? { ...eventDefinitions[id] } : null; }
export function stateOf(id) { return eventState[id] || null; }
export function flowStep(id) {
  const state = stateOf(id);
  return state ? EVENT_FLOW.indexOf(state.status) : -1;
}
export function notifiedCount(id) { const state = stateOf(id); return state ? state.notifications.length : 0; }
export function readCount(id) { const state = stateOf(id); return state ? state.notifications.filter(n => n.read).length : 0; }

// Demo transitions. The concurrent-ack semantics mirror the backend rule:
// only the first acknowledge wins and later tappers see the actual owner.
export function acknowledge(id, name) {
  const state = stateOf(id);
  if (!state || state.status !== 'NOTIFIED' || state.ackBy) return false;
  state.ackBy = name;
  state.ackAt = '刚刚';
  state.status = 'ACKNOWLEDGED';
  return true;
}
export function simulatePeerAck(id) {
  const state = stateOf(id);
  if (!state || state.status !== 'NOTIFIED' || state.ackBy) return false;
  return acknowledge(id, '张伟');
}
export function startProcessing(id) {
  const state = stateOf(id);
  if (!state || state.status !== 'ACKNOWLEDGED') return false;
  state.status = 'PROCESSING';
  return true;
}
export function resolve(id, result) {
  const state = stateOf(id);
  if (!state || (state.status !== 'ACKNOWLEDGED' && state.status !== 'PROCESSING') || !String(result || '').trim()) return false;
  state.result = String(result).trim();
  state.resolvedAt = '刚刚';
  state.status = 'RESOLVED';
  return true;
}
export function followUp(id, note) {
  const state = stateOf(id);
  if (!state || state.status !== 'RESOLVED') return false;
  state.followUpAt = '刚刚';
  state.followUpNote = String(note || '').trim() || '已电话回访，爸爸状态平稳';
  state.status = 'FOLLOW_UP';
  return true;
}
