// Family / elder / consent / delivery design fixtures and view-model mapping.
// The family backend does not exist yet, so this module DEFAULTS TO DEMO and only
// switches to the real API when SHOPRO_GUARD_FAMILY_API is explicitly 'true'.
// This is intentionally the inverse of devices.js (whose backend already exists).
// Fixtures here must never be used as a fallback for a failed device request.
import { reactive } from 'vue';

export const familyApiEnabled = import.meta.env.SHOPRO_GUARD_FAMILY_API === 'true';

// Epoch-ms design timestamps; replaced by server time once the backend lands.
const T_FAMILY = 1793600000000;
const T_CONSENT_GRANTED = 1793650000000;
const T_DELIVERY = 1793660000000;

export const roleLabels = { OWNER: '拥有者', ADMIN: '管理员', MEMBER: '家庭成员' };
export const memberStatusLabels = { ACTIVE: '生效中', REMOVED: '已移除' };
export const consentStatusLabels = { PENDING: '待老人本人确认', GRANTED: '已确认共享', REVOKED: '已撤回' };
export const scopeLabels = { HEALTH_SHARE: '健康数据', ACTIVITY_SHARE: '活动数据', EMOTION_SHARE: '情绪数据', FAMILY_MEMORY: '家庭记忆' };
export const bindingStatusLabels = { PENDING_DELIVERY: '待交付', ACTIVE: '使用中', SUSPENDED: '已暂停', UNBOUND: '已解绑' };
export const deliveryStepLabels = { BIND: '设备绑定', CONSENT: '本人知情确认', SELF_CHECK: '安装自检', NOTICE_TEST: '通知演练' };
export const sessionStatusLabels = { PENDING: '待本人确认', COMPLETED: '已完成', EXPIRED: '已过期', CANCELLED: '已取消' };

export const demoFamily = {
  id: '1001', name: '温暖一家', timezone: 'Asia/Shanghai', ownerMemberId: 'm1', status: 'ACTIVE', version: 3, createdAt: T_FAMILY,
  members: [
    { memberId: 'm1', name: '李女士', role: 'OWNER', status: 'ACTIVE', joinedAt: T_FAMILY },
    { memberId: 'm2', name: '李先生', role: 'ADMIN', status: 'ACTIVE', joinedAt: T_FAMILY },
    { memberId: 'm3', name: '李小妹', role: 'MEMBER', status: 'ACTIVE', joinedAt: T_FAMILY },
  ],
};

// Two elders: one partially confirmed, one fully PENDING to show the un-confirmed gate.
export const demoElders = [
  {
    id: '2001', familyId: '1001', appellation: '爸爸', nameMasked: '李**', birthDate: '1952-03-11', gender: 'MALE',
    contactMasked: '138****2210', status: 'ACTIVE',
    consents: [
      { scopeCode: 'HEALTH_SHARE', status: 'GRANTED', policyVersion: 'v2026-10', effectiveAt: T_CONSENT_GRANTED },
      { scopeCode: 'ACTIVITY_SHARE', status: 'GRANTED', policyVersion: 'v2026-10', effectiveAt: T_CONSENT_GRANTED },
      { scopeCode: 'EMOTION_SHARE', status: 'PENDING', policyVersion: 'v2026-10', effectiveAt: null },
      { scopeCode: 'FAMILY_MEMORY', status: 'PENDING', policyVersion: 'v2026-10', effectiveAt: null },
    ],
  },
  {
    id: '2002', familyId: '1001', appellation: '妈妈', nameMasked: '王**', birthDate: '1955-08-02', gender: 'FEMALE',
    contactMasked: '139****8804', status: 'ACTIVE',
    consents: [
      { scopeCode: 'HEALTH_SHARE', status: 'PENDING', policyVersion: 'v2026-10', effectiveAt: null },
      { scopeCode: 'ACTIVITY_SHARE', status: 'PENDING', policyVersion: 'v2026-10', effectiveAt: null },
      { scopeCode: 'EMOTION_SHARE', status: 'PENDING', policyVersion: 'v2026-10', effectiveAt: null },
      { scopeCode: 'FAMILY_MEMORY', status: 'PENDING', policyVersion: 'v2026-10', effectiveAt: null },
    ],
  },
];

// One ACTIVE binding plus one PENDING_DELIVERY binding to show an unfinished delivery.
export const demoBindings = [
  {
    bindingId: '3001', iotDeviceId: '91', deviceName: '智能睡测仪', status: 'ACTIVE',
    attributionMode: 'PRIMARY', primaryElderId: '2001', elderIds: ['2001'], boundAt: T_DELIVERY,
    delivery: {
      completedAt: T_DELIVERY,
      steps: [
        { code: 'BIND', done: true }, { code: 'CONSENT', done: true }, { code: 'SELF_CHECK', done: true }, { code: 'NOTICE_TEST', done: true },
      ],
    },
  },
  {
    bindingId: '3002', iotDeviceId: '92', deviceName: '健康评估垫', status: 'PENDING_DELIVERY',
    attributionMode: 'SHARED', primaryElderId: null, elderIds: ['2002'], boundAt: null,
    delivery: {
      completedAt: null,
      steps: [
        { code: 'BIND', done: true }, { code: 'CONSENT', done: false }, { code: 'SELF_CHECK', done: false }, { code: 'NOTICE_TEST', done: false },
      ],
    },
  },
];

export const demoConsentSession = { sessionId: '5001', elderId: '2001', requestedScopes: ['EMOTION_SHARE'], status: 'PENDING', expiresAt: T_CONSENT_GRANTED + 86400000 };

// Local-only demo session state; a real session is server-owned and must not be faked as COMPLETED.
export const demoSessionState = reactive({ session: null });

export function formatTime(value) {
  if (!value) return '—';
  const date = new Date(Number(value));
  if (Number.isNaN(date.getTime())) return '—';
  return `${date.getFullYear()}/${date.getMonth() + 1}/${date.getDate()} ${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`;
}

// Age is derived from birthDate on every render; a fixed "72岁" is never stored.
export function elderAge(birthDate) {
  if (!birthDate) return null;
  const birth = new Date(birthDate);
  if (Number.isNaN(birth.getTime())) return null;
  const now = new Date();
  let age = now.getFullYear() - birth.getFullYear();
  const monthDiff = now.getMonth() - birth.getMonth();
  if (monthDiff < 0 || (monthDiff === 0 && now.getDate() < birth.getDate())) age -= 1;
  return age;
}

export function consentStatus(elder, scopeCode) {
  const hit = (elder?.consents || []).find((item) => item.scopeCode === scopeCode);
  return hit ? hit.status : 'PENDING';
}

export function consentOf(elder, scopeCode) {
  return (elder?.consents || []).find((item) => item.scopeCode === scopeCode) || null;
}

// Read gate: health values are visible only after the elder personally granted the scope.
export function canViewHealth(elder, scopeCode = 'HEALTH_SHARE') {
  return consentStatus(elder, scopeCode) === 'GRANTED';
}

// Family members can never grant or re-open a scope on the elder's behalf; always false by design.
export function familyCanGrant() {
  return false;
}

export function mapFamily(raw) {
  if (!raw) return null;
  const owner = (raw.members || []).find((m) => m.memberId === raw.ownerMemberId);
  return { ...raw, memberCount: (raw.members || []).length, ownerName: owner ? owner.name : '—' };
}

export function mapElder(raw) {
  if (!raw) return null;
  return { ...raw, age: elderAge(raw.birthDate), genderLabel: raw.gender === 'MALE' ? '男' : raw.gender === 'FEMALE' ? '女' : '未填写' };
}

export function mapBinding(raw, elders = []) {
  if (!raw) return null;
  const steps = (raw.delivery?.steps || []).map((step) => ({ ...step, label: deliveryStepLabels[step.code] || step.code }));
  const names = (raw.elderIds || []).map((id) => elders.find((e) => e.id === id)?.appellation || '未分配');
  return { ...raw, statusLabel: bindingStatusLabels[raw.status] || raw.status, steps, elderNames: names, doneCount: steps.filter((s) => s.done).length };
}

export function loadFamily() {
  return familyApiEnabled ? null : mapFamily(demoFamily);
}
export function loadElders() {
  return familyApiEnabled ? [] : demoElders.map(mapElder);
}
export function loadBindings(elders) {
  return familyApiEnabled ? [] : demoBindings.map((b) => mapBinding(b, elders || demoElders));
}
