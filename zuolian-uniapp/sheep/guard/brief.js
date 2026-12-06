// Demo-only morning brief (晨报) and periodic reminder (周期提醒) fixtures for the
// guard prototype pages. Never use as a fallback for failed requests.
import { reactive } from 'vue';

export const briefScopeLabels = { SLEEP: '夜间守护', ACTIVITY: '日常活动', NOTICE: '提醒与互动' };

// 晨报事实条目：每条必须带来源与统计时间；缺失/不足时如实说明，不生成「正常」。
export const demoBrief = {
  elderName: '爸爸',
  generatedAt: '今天 07:30',
  items: [
    {
      scope: 'SLEEP', title: '夜间睡眠 7 小时 12 分',
      detail: '凌晨 02:10 与 04:35 各起身一次，五分钟后回床；深睡占比与上周持平。',
      source: '智能睡测仪', statTime: '昨日 21:40 – 今晨 06:40',
    },
    {
      scope: 'ACTIVITY', title: '白天居家活动正常',
      detail: '上午在客厅与卧室之间活动 6 次，午休 52 分钟。',
      source: '健康评估垫 · 床边感应器', statTime: '昨日 08:00 – 20:00',
    },
    {
      scope: 'NOTICE', title: '心率提醒 1 次',
      detail: '09:31 心率超出设定范围，已按事件推送给家人。',
      source: '智能睡测仪', statTime: '昨日 09:31', route: 'messages/event', routeQuery: { id: 'heart' },
    },
    {
      scope: 'NOTICE', title: '收到家书 2 条',
      detail: '李女士、张伟各发来一条语音家书，最新一条今天 08:30。',
      source: '语音家书', statTime: '今天 08:30', route: 'im/letters',
    },
  ],
  gaps: ['求助胸卡昨日离线 2 小时（14:00–16:00），该时段无位置与按钮记录'],
  history: [
    { date: '昨天', summary: '睡眠 6 小时 40 分 · 起身 3 次 · 心率提醒 1 次 · 家书 1 条' },
    { date: '前天', summary: '睡眠 7 小时 05 分 · 起身 2 次 · 无提醒 · 家书 3 条' },
    { date: '11-20', summary: '睡测仪数据不足（离线检修），当日未生成睡眠结论' },
  ],
};

// 周期提醒：确认=家人确认收到提醒文案，不等于实际服药（PRD 13 章口径）。
export const reminderState = reactive({
  reminders: [
    { id: 'r1', title: '服药提醒', time: '每天 08:00 / 20:00', target: '爸爸', receiver: '张伟（管理员）',
      today: { fired: 2, confirmed: 1 }, note: '提醒确认不等于实际服药' },
    { id: 'r2', title: '周末通话提醒', time: '每周六 19:00', target: '爸爸', receiver: '李女士（管理员）',
      today: { fired: 0, confirmed: 0 }, note: '到点提醒家人给爸爸打一通家书语音' },
    { id: 'r3', title: '血压记录提醒', time: '每天 09:00', target: '爸爸', receiver: '李小妹（可看数据）',
      today: { fired: 1, confirmed: 1 }, note: '提醒佩戴胸卡完成当日血压记录' },
  ],
});

export function addReminder({ title, time, receiver }) {
  const reminder = { id: 'r' + (reminderState.reminders.length + 1), title, time, target: '爸爸', receiver, today: { fired: 0, confirmed: 0 }, note: '新建提醒（演示）' };
  reminderState.reminders.push(reminder);
  return reminder;
}
