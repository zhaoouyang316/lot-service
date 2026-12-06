// Demo-only service (套餐/订阅/售后) fixtures for the guard prototype pages.
// Never use as a fallback for failed requests.

// 价格口径对齐 PRD §9 三档订阅（年 399/999/1999）；月付为演示折算价。
export const billingNotes = [
  { label: '收费方式', text: '微信支付（小程序内完成），按月或按年一次性预付' },
  { label: '自动续费', text: '不自动扣费：到期前 7 天提醒，由家人手动续费' },
  { label: '宽限期', text: '到期后 7 天内补缴服务不中断；宽限后软停服（不解绑），数据只读保留 30 天' },
  { label: '退款折算', text: '未使用的整月按剩余天数折算，租赁硬件扣除折旧；金额由服务端计算' },
  { label: '发票', text: '支持人工开具电子发票，提交工单申请' },
];

export const demoPlans = [
  {
    id: 'basic', name: '基础守护', monthPrice: 39, yearPrice: 399,
    tagline: '设备数据与家人协同的基础能力',
    groups: [
      { title: '设备与数据', items: ['绑定设备 2 台', '实时体征与在线状态', '快检不限次 · 简版报告', '7 日趋势与检测记录'] },
      { title: '家人协同', items: ['家庭成员 3 位', '语音家书收发', '事件消息通知'] },
      { title: '服务与支持', items: ['普通客服通道（工单 48 小时响应）'] },
    ],
    limits: ['不含每日晨报与详版监测报告', '不含硬件租赁与上门服务'],
    note: '当前演示家庭所在档位', current: true, purchasable: true,
  },
  {
    id: 'family', name: '家庭守护', monthPrice: 99, yearPrice: 999,
    tagline: '适合 2 位守护对象以上的家庭',
    groups: [
      { title: '设备与数据', items: ['绑定设备 5 台', '每日晨报（07:30 自动生成）', '详版监测报告（上线后自动获得）', '消息留存 24 个月'] },
      { title: '家人协同', items: ['家庭成员 7 位（档位可配）', '周期提醒（服药/通话/记录）', '求助事件处置升级链'] },
      { title: '服务与支持', items: ['优先客服（工单 24 小时响应）', '配网与绑定远程协助'] },
    ],
    limits: ['不含硬件租赁与上门服务'],
    note: '覆盖 PRD 9.2 数量型权益主档', current: false, purchasable: true,
  },
  {
    id: 'care', name: '安心守护', monthPrice: 199, yearPrice: 1999,
    tagline: '含硬件服务与最高响应等级',
    groups: [
      { title: '设备与数据', items: ['家庭守护全部数据权益', '设备回收与数据擦除服务', '换新折价权益'] },
      { title: '家人协同', items: ['家庭守护全部协同权益', '紧急联系人外呼扩容'] },
      { title: '服务与支持', items: ['硬件租赁（睡测仪/评估垫）', '上门检修每自然年 1 次', '专线客服（2 小时响应）'] },
    ],
    limits: [],
    note: '硬件权益以开通页确认为准，未确认交付前不展示为可直接购买',
    current: false, purchasable: false,
  },
];

export const demoSubscription = {
  plan: '基础守护', cycle: '月', price: '39', unit: '月',
  validUntil: '2026-12-11', graceDays: 7, nextCyclePrice: '¥39/月 或 ¥399/年（年付合 ¥33/月）',
  benefits: ['设备实时数据与快检', '简版报告', '语音家书', '家庭成员 3 位'],
  payer: '李女士（管理员 · 付费决策人）',
  retentionNote: '到期后数据只读保留 30 天，不自动解绑设备；宽限期内可补缴恢复。',
};

export const workOrderStatusLabels = { OPEN: '处理中', DONE: '已完成', CLOSED: '已关闭' };

export const demoAftercare = {
  workOrders: [
    { id: 'WO-2118', title: '床垫传感器误报', status: 'OPEN', createdAt: '11-21',
      progress: ['已受理（客服 · 11-21）', '门店检修预约 11-25 上午'], sla: '48 小时内首次响应' },
    { id: 'WO-2096', title: '睡测仪固件升级咨询', status: 'DONE', createdAt: '11-15',
      progress: ['已受理（客服 · 11-15）', 'OTA 远程升级完成（11-16）', '回访确认正常（11-18）'], sla: '已结单' },
  ],
  refunds: [
    { id: 'RF-1132', title: '安心守护首月订阅退款', amount: '¥129', status: '退款中',
      progress: ['申请已受理（11-22）', '原路退回 1–3 个工作日'], note: '退款进度以支付渠道为准' },
  ],
  recycling: {
    device: '旧版健康评估垫（SN 尾号 8821）',
    progress: ['已寄回（11-19）', '检测确认（11-21）', '待数据擦除'],
    note: '退款成功不代表设备数据已清除；擦除完成后会另行通知。',
  },
};
