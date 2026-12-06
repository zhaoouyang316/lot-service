<script lang="ts" setup>
import type { GuardHubImApi } from '#/api/guard/hub-im';

import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue';
import { useRoute } from 'vue-router';

import { useAccessStore } from '@vben/stores';

import { Button, Card, Empty, Input, message, Tag } from 'ant-design-vue';

import { getHubImToken } from '#/api/guard/hub-im';

/**
 * 中控模拟运维页（14 设计 §5）：以设备影子会员身份完整走真实链路 ——
 * 管理员签发 hub token → 原生 WS 连 /infra/ws 收家属留言 → 原生 fetch 调
 * /app-api/im/* 拉历史/发家书（文字+语音文件）。不走 requestClient（那是
 * ADMIN 身份），admin-api 仅用于 token 签发一步。
 */

type WsStatus = 'closed' | 'connecting' | 'error' | 'open';

interface FriendRow {
  userId: number | string;
  nickname: string;
  avatar?: null | string;
  displayName?: null | string;
  device?: boolean;
}

interface ImMessage {
  id: number | string;
  clientMessageId?: null | string;
  senderId: number | string;
  receiverId: number | string;
  type: number;
  content: string;
  status?: null | number;
  sendTime?: null | number;
  parsed?: null | {
    content?: string;
    duration?: number;
    size?: number;
    url?: string;
  };
  recalled?: boolean;
  time?: Date | null;
}

const TEXT_TYPE = 101;
const VOICE_TYPE = 103;
const PRIVATE_CONVERSATION = 1;

/** app-api 直连基地址（同后端绝对地址，不走 vite 代理） */
const APP_API_BASE = `${((import.meta as any).env?.VITE_BASE_URL as string) || window.location.origin}/app-api`;

const deviceNameInput = ref('');
const connected = ref<GuardHubImApi.ImTokenResp | null>(null);
const connecting = ref(false);
const wsStatus = ref<WsStatus>('closed');
const friends = ref<FriendRow[]>([]);
const friendLoading = ref(false);
const activeFriend = ref<FriendRow | null>(null);
const messages = ref<ImMessage[]>([]);
const historyLoading = ref(false);
const draft = ref('');
const sending = ref(false);
const voiceUploading = ref(false);
const playingId = ref<null | string>(null);
const logs = ref<string[]>([]);

const messageBox = ref<HTMLDivElement>();
const voiceFileInput = ref<HTMLInputElement>();

let socket: null | WebSocket = null;
let heartbeatTimer: null | ReturnType<typeof setInterval> = null;
let reconnectTimer: null | ReturnType<typeof setTimeout> = null;
let reconnectAttempts = 0;
let manualClosed = false;
let audio: HTMLAudioElement | null = null;
let clientSeq = 0;

const route = useRoute();

const wsStatusTag = computed(() => {
  const map: Record<WssKey, { color: string; text: string }> = {
    open: { color: 'green', text: 'WS 已连接' },
    connecting: { color: 'blue', text: 'WS 连接中' },
    closed: { color: 'default', text: 'WS 未连接' },
    error: { color: 'red', text: 'WS 连接失败' },
  };
  return map[wsStatus.value];
});
type WssKey = WsStatus;

const expireText = computed(() => {
  if (!connected.value?.expiresTime) return '';
  return new Date(connected.value.expiresTime).toLocaleString();
});

function log(text: string) {
  const ts = new Date().toLocaleTimeString();
  logs.value.unshift(`[${ts}] ${text}`);
  if (logs.value.length > 100) logs.value.length = 100;
}

function tenantId(): string {
  return String(useAccessStore().tenantId ?? 1);
}

/** 「中控设备管理页」跳转预填：/guard/hub-im?deviceName=XXSH.. 自动填入并连接 */
onMounted(() => {
  const dn = route.query.deviceName;
  if (typeof dn === 'string' && dn.trim()) {
    deviceNameInput.value = dn.trim();
    log(`来自管理页的设备名预填：${dn.trim()}，自动连接`);
    void connect();
  }
});

/** 设备身份调 app-api（Bearer 影子会员 token + 当前租户头） */
async function deviceFetch<T>(path: string, init?: RequestInit): Promise<T> {
  if (!connected.value) throw new Error('设备未连接');
  const res = await fetch(APP_API_BASE + path, {
    ...init,
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${connected.value.accessToken}`,
      'tenant-id': tenantId(),
      ...init?.headers,
    },
  });
  const body = await res.json();
  if (body.code !== 0)
    throw new Error(body.msg || `设备端请求失败(${body.code})`);
  return body.data as T;
}

// ---------- 连接 / 断开 ----------
async function connect() {
  const deviceName = deviceNameInput.value.trim();
  if (!deviceName) {
    message.warning('请输入中控设备名（XXSH 序列号）');
    return;
  }
  if (connecting.value) return;
  connecting.value = true;
  try {
    disconnect(true);
    const token = await getHubImToken(deviceName);
    connected.value = token;
    log(`token 签发成功：memberId=${token.memberId}，到期 ${expireText.value}`);
    await loadFriends();
    openWs();
  } catch (error) {
    log(`连接失败：${(error as Error).message}`);
    message.error(`设备连接失败：${(error as Error).message}`);
  } finally {
    connecting.value = false;
  }
}

function disconnect(silent = false) {
  manualClosed = true;
  if (reconnectTimer) {
    clearTimeout(reconnectTimer);
    reconnectTimer = null;
  }
  if (heartbeatTimer) {
    clearInterval(heartbeatTimer);
    heartbeatTimer = null;
  }
  if (socket) {
    socket.close();
    socket = null;
  }
  reconnectAttempts = 0;
  stopAudio();
  if (!silent) {
    connected.value = null;
    wsStatus.value = 'closed';
    friends.value = [];
    activeFriend.value = null;
    messages.value = [];
    log('已断开设备连接');
  }
}

// ---------- WebSocket（设备身份） ----------
function openWs() {
  if (!connected.value) return;
  manualClosed = false;
  const base = (((import.meta as any).env?.VITE_BASE_URL as string) ||
    window.location.origin) as string;
  const wsBase = base.replace(/^http/, 'ws');
  const url = `${wsBase}/infra/ws?token=${connected.value.accessToken}`;
  wsStatus.value = 'connecting';
  const ws = new WebSocket(url);
  socket = ws;

  ws.addEventListener('open', () => {
    if (socket !== ws) return;
    wsStatus.value = 'open';
    reconnectAttempts = 0;
    log('WS 已连接（设备身份）');
    heartbeatTimer = setInterval(() => {
      if (socket === ws && ws.readyState === WebSocket.OPEN) ws.send('ping');
    }, 25_000);
  });

  ws.addEventListener('message', (event) => {
    if (socket !== ws) return;
    if (event.data === 'pong') return;
    try {
      handleWsFrame(JSON.parse(event.data as string));
    } catch {
      // 非 JSON 帧忽略
    }
  });

  ws.addEventListener('close', () => {
    if (socket !== ws) return;
    if (heartbeatTimer) {
      clearInterval(heartbeatTimer);
      heartbeatTimer = null;
    }
    if (manualClosed) {
      wsStatus.value = 'closed';
      return;
    }
    wsStatus.value = 'error';
    scheduleReconnect();
  });

  ws.addEventListener('error', () => {
    if (socket !== ws) return;
    wsStatus.value = 'error';
  });
}

function scheduleReconnect() {
  if (!connected.value || manualClosed || reconnectTimer) return;
  reconnectAttempts += 1;
  if (reconnectAttempts > 5) {
    log('WS 重连超过 5 次，停止；请重新签发 token 后连接');
    message.warning('设备 WS 重连失败，请重新连接（token 可能已过期）');
    return;
  }
  log(`WS 断开，3 秒后第 ${reconnectAttempts} 次重连`);
  reconnectTimer = setTimeout(() => {
    reconnectTimer = null;
    openWs();
  }, 3000);
}

function handleWsFrame(frame: { content?: string; type?: string }) {
  if (frame?.type !== 'im-notification') return;
  let notification: any;
  try {
    notification =
      typeof frame.content === 'string'
        ? JSON.parse(frame.content)
        : frame.content;
  } catch {
    return;
  }
  if (
    !notification ||
    Number(notification.conversationType) !== PRIVATE_CONVERSATION
  ) {
    return;
  }
  const payload = notification.payload;
  if (!payload || payload.id === undefined || payload.id === null) return;
  if (!activeFriend.value) {
    log(`收到离线消息 id=${payload.id}（未选择联系人，切换后可见）`);
    return;
  }
  const peer = String(activeFriend.value.userId);
  if (
    String(payload.senderId) !== peer &&
    String(payload.receiverId) !== peer
  ) {
    return;
  }
  appendMessage(normalize(payload));
  log(`WS 收到消息 id=${payload.id} type=${payload.type}`);
}

// ---------- 好友（家属）----------
async function loadFriends() {
  if (!connected.value) return;
  friendLoading.value = true;
  try {
    const list = await deviceFetch<FriendRow[]>('/im/friend/list');
    friends.value = list || [];
    log(`联系人加载成功：${friends.value.length} 位家属`);
  } catch (error) {
    log(`联系人加载失败：${(error as Error).message}`);
    message.error(`联系人加载失败：${(error as Error).message}`);
  } finally {
    friendLoading.value = false;
  }
}

function selectFriend(row: FriendRow) {
  if (activeFriend.value?.userId === row.userId) return;
  activeFriend.value = row;
  messages.value = [];
  stopAudio();
  loadHistory();
}

// ---------- 历史 / 已读 ----------
function byId(a: ImMessage, b: ImMessage): number {
  const x = BigInt(a.id);
  const y = BigInt(b.id);
  if (x < y) return -1;
  if (x > y) return 1;
  return 0;
}

async function loadHistory() {
  const friend = activeFriend.value;
  if (!friend || !connected.value || historyLoading.value) return;
  historyLoading.value = true;
  try {
    const list = await deviceFetch<ImMessage[]>(
      `/im/message/private/list?receiverId=${friend.userId}&limit=50`,
    );
    messages.value = (list || [])
      .map((item) => normalize(item))
      .filter(Boolean)
      .toSorted(byId);
    log(`历史消息加载成功：${messages.value.length} 条（${friend.nickname}）`);
    markRead();
    scrollToBottom();
  } catch (error) {
    message.error(`历史消息加载失败：${(error as Error).message}`);
  } finally {
    historyLoading.value = false;
  }
}

async function markRead() {
  const friend = activeFriend.value;
  if (!friend || !connected.value) return;
  const peer = String(friend.userId);
  const incoming = messages.value.filter(
    (m) => String(m.senderId) === peer && !m.recalled,
  );
  const last = incoming[incoming.length - 1];
  if (!last) return;
  try {
    await deviceFetch(
      `/im/message/private/read?receiverId=${friend.userId}&messageId=${last.id}`,
      { method: 'PUT' },
    );
  } catch {
    // 已读失败不影响主流程
  }
}

// ---------- 消息渲染辅助 ----------
function normalize(raw: any): ImMessage {
  if (!raw) return raw;
  let parsed: ImMessage['parsed'] = null;
  if (typeof raw.content === 'string' && raw.content) {
    try {
      parsed = JSON.parse(raw.content);
    } catch {
      parsed = null;
    }
  }
  const time = typeof raw.sendTime === 'number' ? new Date(raw.sendTime) : null;
  return {
    ...raw,
    parsed,
    time,
    recalled: raw.status != null && raw.status !== 0,
  };
}

function appendMessage(msg: ImMessage | null | undefined) {
  if (!msg || msg.id === undefined || msg.id === null) return;
  if (messages.value.some((m) => String(m.id) === String(msg.id))) return;
  messages.value.push(msg);
  messages.value.sort(byId);
  if (String(msg.senderId) === String(activeFriend.value?.userId)) markRead();
  scrollToBottom();
}

function scrollToBottom() {
  nextTick(() => {
    if (messageBox.value)
      messageBox.value.scrollTop = messageBox.value.scrollHeight;
  });
}

function isSelf(msg: ImMessage) {
  return (
    connected.value != null &&
    String(msg.senderId) === String(connected.value.memberId)
  );
}

function formatTimeDivider(date: Date | null | undefined) {
  if (!date) return '';
  const now = new Date();
  const hm = `${pad(date.getHours())}:${pad(date.getMinutes())}`;
  if (date.toDateString() === now.toDateString()) return hm;
  const yesterday = new Date(now);
  yesterday.setDate(now.getDate() - 1);
  if (date.toDateString() === yesterday.toDateString()) return `昨天 ${hm}`;
  if (date.getFullYear() === now.getFullYear()) {
    return `${date.getMonth() + 1}月${date.getDate()}日 ${hm}`;
  }
  return `${date.getFullYear()}年${date.getMonth() + 1}月${date.getDate()}日 ${hm}`;
}

function pad(n: number) {
  return n < 10 ? `0${n}` : `${n}`;
}

const renderRows = computed(() => {
  const rows: Array<
    { divider: string; key: string } | { key: string; msg: ImMessage }
  > = [];
  let lastTime: Date | null = null;
  for (const m of messages.value) {
    if (
      m.time &&
      (!lastTime || m.time.getTime() - lastTime.getTime() > 5 * 60 * 1000)
    ) {
      rows.push({ key: `d-${m.id}`, divider: formatTimeDivider(m.time) });
    }
    if (m.time) lastTime = m.time;
    rows.push({ key: `m-${m.id}`, msg: m });
  }
  return rows;
});

// ---------- 发送 ----------
function clientMessageId() {
  clientSeq += 1;
  return `admin-hub-${Date.now()}-${clientSeq}-${Math.random().toString(36).slice(2, 8)}`;
}

async function sendPayload(type: number, content: unknown) {
  const friend = activeFriend.value;
  if (!friend || !connected.value || sending.value) return;
  sending.value = true;
  try {
    const raw = await deviceFetch<ImMessage>('/im/message/private/send', {
      method: 'POST',
      body: JSON.stringify({
        clientMessageId: clientMessageId(),
        receiverId: friend.userId,
        type,
        content: JSON.stringify(content),
      }),
    });
    appendMessage(normalize(raw));
    log(`消息发送成功 id=${raw?.id}`);
  } catch (error) {
    message.error(`发送失败：${(error as Error).message}`);
    log(`消息发送失败：${(error as Error).message}`);
  } finally {
    sending.value = false;
  }
}

async function sendText() {
  const text = draft.value.trim();
  if (!text) return;
  await sendPayload(TEXT_TYPE, { content: text });
  draft.value = '';
}

function probeAudioDuration(file: File): Promise<number> {
  return new Promise((resolve) => {
    const url = URL.createObjectURL(file);
    const el = document.createElement('audio');
    el.preload = 'metadata';
    el.src = url;
    el.addEventListener('loadedmetadata', () => {
      URL.revokeObjectURL(url);
      resolve(Number.isFinite(el.duration) ? el.duration : 0);
    });
    el.addEventListener('error', () => {
      URL.revokeObjectURL(url);
      resolve(0);
    });
  });
}

async function uploadVoiceFile(file: File): Promise<string> {
  if (!connected.value) throw new Error('设备未连接');
  const form = new FormData();
  form.append('file', file);
  form.append('directory', 'im/voice');
  const res = await fetch(`${APP_API_BASE}/infra/file/upload`, {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${connected.value.accessToken}`,
      'tenant-id': tenantId(),
    },
    body: form,
  });
  const body = await res.json();
  if (body.code !== 0) throw new Error(body.msg || '语音上传失败');
  return body.data as string;
}

async function handleVoiceFile(event: Event) {
  const input = event.target as HTMLInputElement;
  const file = input.files?.[0];
  input.value = '';
  if (!file) return;
  if (voiceUploading.value) return;
  voiceUploading.value = true;
  try {
    const duration = await probeAudioDuration(file);
    const url = await uploadVoiceFile(file);
    await sendPayload(VOICE_TYPE, {
      url,
      duration: Math.max(1, Math.round(duration) || 1),
      size: file.size,
    });
  } catch (error) {
    message.error(`语音发送失败：${(error as Error).message}`);
    log(`语音发送失败：${(error as Error).message}`);
  } finally {
    voiceUploading.value = false;
  }
}

// ---------- 语音播放 ----------
function stopAudio() {
  if (audio) {
    audio.pause();
    audio = null;
  }
  playingId.value = null;
}

function togglePlay(msg: ImMessage) {
  const url = msg.parsed?.url;
  if (!url) return;
  if (playingId.value === String(msg.id)) {
    stopAudio();
    return;
  }
  stopAudio();
  audio = new Audio(url);
  playingId.value = String(msg.id);
  audio.addEventListener('ended', () => stopAudio());
  audio.addEventListener('error', () => {
    stopAudio();
    message.error('语音播放失败');
  });
  audio.play();
}

onBeforeUnmount(() => {
  disconnect(true);
  connected.value = null;
});
</script>

<template>
  <div class="flex flex-col gap-3 p-2">
    <!-- 连接区 -->
    <Card size="small" title="中控设备连接">
      <div class="flex flex-wrap items-center gap-3">
        <Input
          v-model:value="deviceNameInput"
          :disabled="connecting"
          class="w-72"
          placeholder="中控设备名（XXSH 序列号，同 X-Hub-Id）"
          @press-enter="connect"
        />
        <Button :loading="connecting" type="primary" @click="connect">
          连接设备
        </Button>
        <Button :disabled="!connected" @click="disconnect()">断开</Button>
        <Tag :color="wsStatusTag?.color">{{ wsStatusTag?.text }}</Tag>
        <template v-if="connected">
          <Tag color="cyan">设备 {{ connected.deviceName }}</Tag>
          <Tag>影子 memberId {{ connected.memberId }}</Tag>
          <span class="text-xs text-gray-500">
            token 到期：{{ expireText }}
          </span>
        </template>
      </div>
    </Card>

    <!-- 主体：联系人 + 聊天 -->
    <div v-if="connected" class="flex gap-3" style="min-height: 520px">
      <!-- 联系人列表 -->
      <Card size="small" title="联系人（家属）" class="w-64 shrink-0">
        <div v-if="friendLoading" class="p-4 text-center text-gray-400">
          加载中…
        </div>
        <Empty
          v-else-if="!friends.length"
          description="暂无联系人（绑定后建立）"
        />
        <div v-else class="flex flex-col">
          <div
            v-for="f in friends"
            :key="String(f.userId)"
            class="cursor-pointer rounded px-3 py-2 hover:bg-gray-100 dark:hover:bg-gray-700"
            :class="[
              activeFriend?.userId === f.userId
                ? 'bg-blue-50 dark:bg-gray-700'
                : '',
            ]"
            @click="selectFriend(f)"
          >
            <div class="flex items-center gap-2">
              <div
                class="h-8 w-8 shrink-0 overflow-hidden rounded-full bg-gray-200"
              >
                <img
                  v-if="f.avatar"
                  :src="f.avatar"
                  alt=""
                  class="h-full w-full object-cover"
                />
              </div>
              <div class="min-w-0 flex-1">
                <div class="truncate text-sm font-medium">
                  {{ f.displayName || f.nickname }}
                </div>
                <div class="truncate text-xs text-gray-400">
                  id {{ f.userId }}{{ f.device ? ' · 设备' : ' · 家属' }}
                </div>
              </div>
            </div>
          </div>
        </div>
      </Card>

      <!-- 聊天面板 -->
      <Card
        size="small"
        class="flex-1"
        :title="
          activeFriend
            ? `与 ${activeFriend.displayName || activeFriend.nickname} 的留言`
            : '聊天面板'
        "
      >
        <template #extra>
          <Button size="small" @click="loadHistory">刷新</Button>
        </template>
        <div class="flex h-[480px] flex-col">
          <div ref="messageBox" class="flex-1 overflow-y-auto pr-1">
            <div v-if="historyLoading" class="p-6 text-center text-gray-400">
              加载中…
            </div>
            <Empty
              v-else-if="!messages.length"
              description="暂无留言：家属从小程序发来文字/语音，或在此向家属发送家书"
            />
            <template v-else>
              <template v-for="row in renderRows" :key="row.key">
                <div
                  v-if="'divider' in row"
                  class="my-2 text-center text-xs text-gray-400"
                >
                  {{ row.divider }}
                </div>
                <div
                  v-else
                  :key="String(row.msg.id)"
                  class="mb-3 flex"
                  :class="isSelf(row.msg) ? 'justify-end' : 'justify-start'"
                >
                  <div
                    class="max-w-[70%] rounded-lg px-3 py-2 text-sm"
                    :class="
                      isSelf(row.msg)
                        ? 'bg-blue-500 text-white'
                        : 'bg-gray-100 dark:bg-gray-700'
                    "
                  >
                    <template v-if="row.msg.recalled">
                      <span class="text-xs opacity-60">消息已撤回</span>
                    </template>
                    <template v-else-if="row.msg.type === TEXT_TYPE">
                      {{ row.msg.parsed?.content }}
                    </template>
                    <template v-else-if="row.msg.type === VOICE_TYPE">
                      <button
                        class="flex items-center gap-2"
                        @click="togglePlay(row.msg)"
                      >
                        <span>{{
                          playingId === String(row.msg.id) ? '⏸' : '▶'
                        }}</span>
                        <span>语音 {{ row.msg.parsed?.duration || 1 }}″</span>
                      </button>
                    </template>
                    <template v-else>
                      <span class="text-xs opacity-60">暂不支持的消息类型</span>
                    </template>
                  </div>
                </div>
              </template>
            </template>
          </div>
          <!-- 输入区 -->
          <div class="flex items-center gap-2 border-t pt-3">
            <Input
              v-model:value="draft"
              :disabled="!activeFriend || sending"
              class="flex-1"
              placeholder="以设备身份发送家书…"
              @press-enter="sendText"
            />
            <Button
              :disabled="!activeFriend || !draft.trim() || sending"
              :loading="sending"
              type="primary"
              @click="sendText"
            >
              发送
            </Button>
            <Button
              :disabled="!activeFriend || voiceUploading"
              :loading="voiceUploading"
              @click="voiceFileInput?.click()"
            >
              发语音文件
            </Button>
            <input
              ref="voiceFileInput"
              accept="audio/*"
              class="hidden"
              type="file"
              @change="handleVoiceFile"
            />
          </div>
        </div>
      </Card>
    </div>

    <!-- 运维日志 -->
    <Card v-if="connected" size="small" title="运维日志">
      <div class="max-h-40 overflow-y-auto font-mono text-xs text-gray-500">
        <div v-for="(line, index) in logs" :key="index">{{ line }}</div>
        <div v-if="!logs.length" class="text-gray-400">暂无日志</div>
      </div>
    </Card>
  </div>
</template>
