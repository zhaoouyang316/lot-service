// 语音家书 · 私聊框架常量（2026-11-16 需求 18：复制 pages/chat 客服框架到 guard 域，
// 对接层从 KeFu 换成 IM 私聊；原 pages/chat 一律不动）。类型对齐后端 ImContentTypeEnum。
export const ImContentType = {
  TEXT: 101, // 文本 {"content"}
  IMAGE: 102, // 图片 {"url"}
  VOICE: 103, // 语音 {url, duration(秒), size(字节)}
  VIDEO: 104,
  FILE: 105,
  FACE: 115, // 表情贴图
  FRIEND_ADD: 1204, // 成为好友系统气泡
  RTC_CALL_START: 1610,
  RTC_CALL_END: 1611,
  RECALL: 2101,
  // 仅 WS 通知、非消息行：RECEIPT=对端已读（已听），READ=自己多端已读同步
  RECEIPT: 2200,
  READ: 2201,
};

export const ImConversationType = { PRIVATE: 1, GROUP: 2 };

// yudao /infra/ws 的 IM 通知帧外层 type（payload 内才是 contentType）
export const ImWsNotificationType = 'im-notification';
