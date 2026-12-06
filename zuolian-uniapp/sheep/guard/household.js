// Demo-only household fixtures (family / role / consent) for the guard prototype pages.
// Replaces the old sheep/guard/family.js role model (OWNER/ADMIN/MEMBER) with the
// authoritative 06 角色与权限设计 role set: OWNER / ADMIN / VIEWER / NOTIFY_ONLY
// (stored 4 values, UI shows 3 tiers). Never use as a fallback for failed requests.
import { reactive } from 'vue';

export const roleLabels = { OWNER: '管理员', ADMIN: '管理员', VIEWER: '可看数据', NOTIFY_ONLY: '仅收通知' };
export const roleHints = {
  OWNER: '家庭负责人 · 拥有管理员全部权限，可移交',
  ADMIN: '可管理成员、设备与提醒',
  VIEWER: '可查看分享范围内的数据',
  NOTIFY_ONLY: '看不到设备详情，仅接收紧急与关注通知',
};
export const memberStatusLabels = { ACTIVE: '生效中', REMOVED: '已移除' };
export const consentTierLabels = { SERVICE: '服务必需', MARKETING: '营销推荐', SENSITIVE: '敏感内容' };
export const consentTierHints = {
  SERVICE: '运行守护服务必需，不可关闭',
  MARKETING: '默认关闭，老人可在中控开启',
  SENSITIVE: '需单独同意，可随时撤回',
};
export const scopeLabels = { HEALTH: '健康数据', ACTIVITY: '活动数据', EMOTION: '情绪数据', MEMORY: '家庭记忆' };
export const scopeStatusLabels = { PENDING: '待本人确认', GRANTED: '已确认共享', REVOKED: '已撤回' };

const DEMO_BASE = 1764123360000; // 2026-11-23 09:36 local demo timeline anchor.

export const householdState = reactive({
  currentMemberId: 'm1',
  family: { name: '李家', memberLimit: 7, createdAt: DEMO_BASE - 86400000 * 210 },
  members: [
    { id: 'm1', name: '李女士', relation: '女儿', role: 'OWNER', isPayer: true, status: 'ACTIVE', joinedAt: DEMO_BASE - 86400000 * 210 },
    { id: 'm2', name: '张伟', relation: '儿子', role: 'ADMIN', isPayer: false, status: 'ACTIVE', joinedAt: DEMO_BASE - 86400000 * 180 },
    { id: 'm3', name: '李小妹', relation: '孙女', role: 'VIEWER', isPayer: false, status: 'ACTIVE', joinedAt: DEMO_BASE - 86400000 * 32 },
    { id: 'm4', name: '周姨', relation: '远亲', role: 'NOTIFY_ONLY', isPayer: false, status: 'ACTIVE', joinedAt: DEMO_BASE - 86400000 * 12 },
  ],
  elders: [
    {
      id: 'e1', name: '爸爸', callName: '老李', birthDate: '1949-05-20', contact: '138****5678', deviceCount: 2,
      tiers: { SERVICE: 'GRANTED', MARKETING: 'CLOSED', SENSITIVE: 'GRANTED' },
      scopes: [
        { code: 'HEALTH', status: 'GRANTED', time: '11-05 10:12' },
        { code: 'ACTIVITY', status: 'GRANTED', time: '11-05 10:12' },
        { code: 'EMOTION', status: 'PENDING', time: '11-22 18:40' },
        { code: 'MEMORY', status: 'REVOKED', time: '11-10 15:03' },
      ],
    },
    {
      id: 'e2', name: '妈妈', callName: '王阿姨', birthDate: '1952-11-08', contact: '139****2211', deviceCount: 3,
      tiers: { SERVICE: 'GRANTED', MARKETING: 'CLOSED', SENSITIVE: 'CLOSED' },
      scopes: [
        { code: 'HEALTH', status: 'GRANTED', time: '11-08 09:30' },
        { code: 'ACTIVITY', status: 'GRANTED', time: '11-08 09:30' },
        { code: 'EMOTION', status: 'REVOKED', time: '11-15 20:11' },
        { code: 'MEMORY', status: 'PENDING', time: '11-21 16:25' },
      ],
    },
  ],
  consentSessions: [],
  invites: [],
});

export function currentMember() { return householdState.members.find(m => m.id === householdState.currentMemberId) || householdState.members[0]; }
export function isCurrent(role) { return currentMember().role === role; }
export function canManageMembers() { const role = currentMember().role; return role === 'OWNER' || role === 'ADMIN'; }
export function isOwner() { return currentMember().role === 'OWNER'; }
export function isPayer() { return currentMember().isPayer === true; }
export function elderById(id) { return householdState.elders.find(e => e.id === id) || null; }
export function activeSessions(elderId) { return householdState.consentSessions.filter(s => s.elderId === elderId && (s.status === 'PENDING' || s.status === 'GRANTED')); }
export function elderAge(birthDate) {
  if (!birthDate) return '';
  const birth = new Date(birthDate.replace(/-/g, '/'));
  if (Number.isNaN(birth.getTime())) return '';
  const now = new Date();
  let age = now.getFullYear() - birth.getFullYear();
  const beforeBirthday = now.getMonth() < birth.getMonth() || (now.getMonth() === birth.getMonth() && now.getDate() < birth.getDate());
  if (beforeBirthday) age -= 1;
  return age + ' 岁';
}
export function formatJoined(joinedAt) {
  const d = new Date(joinedAt);
  const pad = n => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} 加入`;
}

// ---- Role switch (demo-only) ------------------------------------------------
export function switchMember(memberId) { householdState.currentMemberId = memberId; }

// ---- Member management (demo state transitions) -----------------------------
export function changeRole(memberId, role) {
  const member = householdState.members.find(m => m.id === memberId);
  if (!member || member.role === 'OWNER' || role === 'OWNER') return false;
  member.role = role;
  return true;
}
export function removeMember(memberId) {
  const member = householdState.members.find(m => m.id === memberId);
  if (!member || member.role === 'OWNER') return false;
  member.status = 'REMOVED';
  householdState.members = householdState.members.filter(m => m.id !== memberId);
  return true;
}

// ---- Invite (demo; token shown once, 24h expiry) -----------------------------
export function createInvite({ role, minor, relation }) {
  const invite = {
    id: 'inv-' + (householdState.invites.length + 1),
    role: minor ? 'NOTIFY_ONLY' : role,
    relation: relation || '家人',
    minor: !!minor,
    token: String(Math.floor(100000 + Math.random() * 900000)),
    expiresAt: Date.now() + 24 * 3600 * 1000,
    createdAt: Date.now(),
  };
  householdState.invites.push(invite);
  return invite;
}

// ---- Consent sessions (demo; hub side simulated explicitly) -----------------
export function startConsentSession(elderId, scopeCodes) {
  const elder = elderById(elderId);
  if (!elder || !scopeCodes.length) return null;
  if (householdState.consentSessions.some(s => s.elderId === elderId && s.status === 'PENDING')) return null;
  const session = {
    id: 'cs-' + (householdState.consentSessions.length + 1),
    elderId, scopes: [...scopeCodes], status: 'PENDING',
    createdAt: Date.now(), expiresAt: Date.now() + 24 * 3600 * 1000,
    playbackVersion: null, confirmedAt: null, confirmChannel: null, recognizedText: null, revokedAt: null,
  };
  householdState.consentSessions.push(session);
  return session;
}
export function sessionById(id) { return householdState.consentSessions.find(s => s.id === id) || null; }

// Demo-only: simulate the hub (中控) completing the three-step consent flow.
export function simulateHubConfirm(sessionId) {
  const session = sessionById(sessionId);
  if (!session || session.status !== 'PENDING') return false;
  session.status = 'GRANTED';
  session.confirmedAt = Date.now();
  session.confirmChannel = '中控语音「我知道了」';
  session.recognizedText = '我知道了';
  session.playbackVersion = 'v1.3';
  const elder = elderById(session.elderId);
  if (elder) session.scopes.forEach(code => {
    const scope = elder.scopes.find(s => s.code === code);
    if (scope) { scope.status = 'GRANTED'; scope.time = '刚刚'; }
  });
  return true;
}
// Demo-only: simulate the elder revoking sharing on the hub side.
export function simulateHubRevoke(elderId, scopeCode) {
  const elder = elderById(elderId);
  if (!elder) return false;
  const scope = elder.scopes.find(s => s.code === scopeCode);
  if (scope) { scope.status = 'REVOKED'; scope.time = '刚刚'; }
  householdState.consentSessions.forEach(s => {
    if (s.elderId === elderId && s.status === 'GRANTED' && s.scopes.includes(scopeCode)) { s.status = 'REVOKED'; s.revokedAt = Date.now(); }
  });
  return true;
}
export function expireSession(sessionId) {
  const session = sessionById(sessionId);
  if (!session || session.status !== 'PENDING') return false;
  session.status = 'EXPIRED';
  return true;
}
