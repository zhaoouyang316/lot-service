import request from '@/sheep/request';
import FileApi from '@/sheep/api/infra/file';

// Guard IM (14 design): family member <-> device shadow member over MEMBER auth.
// Mirrors sheep/api/guard/device.js call style; base path /im/* maps to app-api IM module.
async function call(url, method = 'GET', data = {}) {
  const result = await request({
    url: '/im' + url,
    method,
    data,
    custom: { auth: true, showLoading: false, showError: false },
  });
  if (!result || result.code !== 0) throw new Error(result?.msg || '留言服务暂不可用');
  return result.data;
}

// Send dedupe key: backend unique index on (senderId, clientMessageId).
let seq = 0;
function clientMessageId() {
  seq = (seq + 1) % 10000;
  return `${Date.now()}-${seq}-${Math.random().toString(36).slice(2, 10)}`;
}

// Message content types (ImContentTypeEnum on the server). RECEIPT/READ are
// ws-notification-only types (never message rows): RECEIPT = peer read my
// message (28 design §3: 已听 receipt), READ = my own multi-device read sync.
export const ImContentType = { TEXT: 101, IMAGE: 102, VOICE: 103, RECEIPT: 2200, READ: 2201 };

const ImApi = {
  // Experimental member -> admin LiveKit H5 room. Does not use the admin RTC identity or login token in URLs.
  createH5TestCall: () => call('/rtc/h5-test/create', 'POST'),
  friendList: () => call('/friend/list'),
  // Conversation summaries for the guard messages page (family tab): one row per
  // friend (device shadow included), latest message + unread count.
  conversations: () => call('/message/private/conversations'),
  // content is a JSON string: TEXT {content}, IMAGE {url}, VOICE {url, duration, size}
  sendMessage: (receiverId, type, content) =>
    call('/message/private/send', 'POST', {
      clientMessageId: clientMessageId(),
      receiverId,
      type,
      content,
    }),
  // Cursor list from newest to older; empty maxId starts at the latest message.
  listMessages: (receiverId, maxId, limit = 30) => {
    const data = { receiverId, limit };
    if (maxId) data.maxId = maxId;
    return call('/message/private/list', 'GET', data);
  },
  // PUT with @RequestParam: query must stay on the url, not in the body.
  readMessages: (receiverId, messageId) =>
    call(`/message/private/read?receiverId=${receiverId}&messageId=${messageId}`, 'PUT'),
  maxReadMessageId: (peerId) => call('/message/private/max-read-message-id', 'GET', { peerId }),
  // 长按消息操作（2026-11-17 需求 18 补充）：撤回走现有 recall 端点（仅自己消息、5 分钟内，双方 WS 同步）；
  // 删除 = 双方彻底删除（后端逻辑删，无 WS 实时推送，对端刷新后消息消失）。
  recallMessage: (id) => call(`/message/private/recall?id=${id}`, 'DELETE'),
  deleteMessage: (id) => call(`/message/private/delete?id=${id}`, 'DELETE'),
  uploadImage: async (filePath) => {
    const result = await FileApi.uploadFile(filePath, 'im/image');
    const url = typeof result?.data === 'string' ? result.data.trim() : '';
    if (result?.code !== 0 || !url) throw new Error(result?.msg || '图片上传失败，请重试');
    return url;
  },
  uploadVoice: async (filePath) => {
    const result = await FileApi.uploadFile(filePath, 'im/voice');
    if (!result || !result.data) throw new Error('语音上传失败，请重试');
    return String(result.data).trim(); // 后端返回的 URL 可能带前导空格，入库前清掉，避免播放端 readFile 报错
  },
};

export default ImApi;
