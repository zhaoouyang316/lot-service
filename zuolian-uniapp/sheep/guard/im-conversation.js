import { ImContentType } from '@/sheep/api/im';

function formatMessageTime(value) {
  if (value == null || value === '') return '';
  const raw = String(value);
  const date = /^\d+$/.test(raw) ? new Date(Number(raw)) : new Date(raw.replace(' ', 'T'));
  if (Number.isNaN(date.getTime())) return '';
  const now = new Date();
  const minutes = String(date.getMinutes()).padStart(2, '0');
  const hours = String(date.getHours()).padStart(2, '0');
  if (date.toDateString() === now.toDateString()) return hours + ':' + minutes;
  const yesterday = new Date(now);
  yesterday.setDate(now.getDate() - 1);
  if (date.toDateString() === yesterday.toDateString()) return '昨天';
  const day = (date.getMonth() + 1) + '月' + date.getDate() + '日';
  return date.getFullYear() === now.getFullYear() ? day : date.getFullYear() + '年' + day;
}

function summarizeMessage(conversation) {
  const raw = conversation.lastMessageContent;
  if (conversation.lastMessageId == null && conversation.lastMessageType == null && !raw) return '暂无留言';
  const type = Number(conversation.lastMessageType);
  if (Number(conversation.lastMessageStatus) === 2 || type === 2101) return '消息已撤回';

  let content = raw;
  if (typeof raw === 'string') {
    try { content = JSON.parse(raw); } catch { content = raw; }
  }

  switch (type) {
    case ImContentType.TEXT: {
      const text = typeof content === 'string' ? content : content?.content;
      return typeof text === 'string' && text.trim() ? text.trim() : '[文字]';
    }
    case ImContentType.IMAGE: return '[图片]';
    case ImContentType.VOICE: {
      const seconds = Number(content?.duration);
      return Number.isFinite(seconds) && seconds > 0 ? '[语音] ' + seconds + '″' : '[语音]';
    }
    case 104: return '[视频]';
    case 105: return '[文件]';
    case 108: return '[名片]';
    case 115: return '[表情]';
    case 1204: return '已成为好友';
    case 1610:
    case 1611: return '[语音通话]';
    default: return '[消息]';
  }
}

export function toFamilyConversationCard(conversation) {
  const name = conversation.peerName?.trim() || (conversation.device ? '中控设备' : '家人');
  return {
    id: 'im-' + conversation.peerId,
    peerId: String(conversation.peerId),
    lastMessageId: conversation.lastMessageId,
    title: name,
    initial: Array.from(name)[0],
    time: formatMessageTime(conversation.lastMessageSendTime),
    description: summarizeMessage(conversation),
    unreadCount: Number(conversation.unreadCount) || 0,
  };
}
