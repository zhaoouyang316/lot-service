<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}" :title="peerName || '留言'">
    <view class="guard-page">
      <view class="im-list" :style="keyboardHeight ? { paddingBottom: keyboardHeight + 90 + 'px' } : {}">
        <view v-if="loading" class="g-empty">正在读取留言…</view>
        <view v-else-if="error" class="g-empty"><text>{{error}}</text><button class="ss-reset-button g-secondary" @tap="loadHistory">重新加载</button></view>
        <view v-else-if="!messages.length" class="g-empty">暂无留言<br/>发一条文字或语音吧</view>
        <template v-for="row in renderRows" :key="row.key">
          <view v-if="row.divider" class="im-divider">{{ row.divider }}</view>
          <view v-else :id="'msg-' + row.msg.id" class="im-row" :class="{ 'im-row-self': row.self }">
            <text class="im-avatar" :class="{ 'im-avatar-device': !row.self }">{{ row.self ? '我' : peerInitial }}</text>
            <view v-if="row.msg.recalled" class="im-bubble im-bubble-muted">消息已撤回</view>
            <view v-else-if="row.msg.type === ImContentType.TEXT" class="im-bubble im-bubble-text">{{ row.msg.parsed?.content }}</view>
            <view v-else-if="row.msg.type === ImContentType.VOICE" class="im-bubble im-bubble-voice" :class="{ 'im-voice-playing': String(playingId) === String(row.msg.id) }" :style="{ minWidth: voiceBubbleWidth(row.msg) + 'px' }" @tap="togglePlay(row.msg)">
              <view class="im-voice-icon"><view class="im-voice-bar" /><view class="im-voice-bar" /><view class="im-voice-bar" /></view>
              <text class="im-voice-duration">{{ row.msg.parsed?.duration || 1 }}″</text>
            </view>
            <view v-else class="im-bubble im-bubble-muted">暂不支持的消息类型</view>
            <!-- 28 设计 §三：仅最后一条我方消息挂「已听/未听」小字，打开会话即已听（D16） -->
            <text v-if="row.receipt" class="im-receipt">{{ row.receipt }}</text>
          </view>
        </template>
      </view>

      <view class="im-input-bar" :style="keyboardHeight ? { bottom: keyboardHeight + 'px' } : {}">
        <view class="im-input-wrap">
          <input v-model="draft" class="im-input" :adjust-position="false" confirm-type="send" :maxlength="500" placeholder="发文字留言…" @confirm="sendText" />
        </view>
        <view class="im-voice-btn" :class="{ 'im-voice-btn-recording': recording }" @touchstart.prevent="startRecord" @touchend.prevent="finishRecord" @touchcancel="cancelRecord">{{ recording ? '录音中' : '按住说话' }}</view>
        <view class="im-send" :class="{ 'im-send-disabled': !draft.trim() || sending }" @tap="sendText">发送</view>
      </view>

      <view v-if="recording" class="im-record-mask" @touchmove.stop.prevent>
        <view class="im-record-panel">
          <view class="im-record-waves"><view class="im-voice-bar" /><view class="im-voice-bar" /><view class="im-voice-bar" /><view class="im-voice-bar" /><view class="im-voice-bar" /></view>
          <text class="im-record-seconds">{{ recordSeconds }}s</text>
          <text class="im-record-tip">松开手指，发送语音</text>
          <view class="im-record-cancel" @tap="cancelRecord">取消</view>
        </view>
      </view>
    </view>
  </s-layout>
</template>

<script setup>
  // Guard IM chat (14 design): text + voice mail over app-api, realtime receive over
  // the yudao /infra/ws channel (im-notification frames). WS url/token and heartbeat
  // reuse the kefu useWebSocket hook from the main package.
  import { computed, nextTick, onUnmounted, ref } from 'vue';
  import { onLoad } from '@dcloudio/uni-app';
  import $store from '@/sheep/store';
  import ImApi, { ImContentType } from '@/sheep/api/im';
  import { useWebSocket } from '@/pages/chat/util/useWebSocket';

  const peerId = ref('');
  const peerName = ref('');
  const messages = ref([]);
  const loading = ref(false);
  const error = ref('');
  const loaded = ref(false);
  const draft = ref('');
  const sending = ref(false);
  const recording = ref(false);
  const recordSeconds = ref(0);
  const playingId = ref(null);
  const keyboardHeight = ref(0);

  const myId = computed(() => $store('user')?.userInfo?.id ?? null);
  const peerInitial = computed(() => (peerName.value || '守护').trim().charAt(0));
  // ---------- 已听回执（28 设计 §三）: peer 的 max-read-message-id，进页拉一次 + WS RECEIPT 实时刷新 ----------
  const peerMaxReadId = ref(null);

  // ---------- message normalize ----------
  // sendTime arrives as epoch millis (TimestampLocalDateTimeSerializer); ids may be
  // string when the server snowflake exceeds JS safe integer, so compare via String().
  // Snowflake ids arrive as strings (beyond JS safe integer): compare via BigInt.
  function byId(a, b) { return BigInt(a.id) - BigInt(b.id); }
  function parseTime(value) {
    if (value == null) return null;
    if (typeof value === 'number') return new Date(value);
    const date = new Date(String(value).replace(/-/g, '/'));
    return isNaN(date.getTime()) ? null : date;
  }
  function normalize(raw) {
    if (!raw) return null;
    let parsed = null;
    if (typeof raw.content === 'string' && raw.content) {
      try { parsed = JSON.parse(raw.content); } catch (e) { parsed = null; }
    }
    return { ...raw, parsed, time: parseTime(raw.sendTime), recalled: raw.status != null && raw.status !== 0 };
  }
  function pad(n) { return n < 10 ? '0' + n : '' + n; }
  function formatTime(date) {
    const now = new Date();
    const hm = `${pad(date.getHours())}:${pad(date.getMinutes())}`;
    if (date.toDateString() === now.toDateString()) return hm;
    const yesterday = new Date(now);
    yesterday.setDate(now.getDate() - 1);
    if (date.toDateString() === yesterday.toDateString()) return `昨天 ${hm}`;
    if (date.getFullYear() === now.getFullYear()) return `${date.getMonth() + 1}月${date.getDate()}日 ${hm}`;
    return `${date.getFullYear()}年${date.getMonth() + 1}月${date.getDate()}日 ${hm}`;
  }
  const renderRows = computed(() => {
    const rows = [];
    let lastTime = null;
    let lastSelfId = null;
    for (const m of messages.value) {
      if (myId.value != null && String(m.senderId) === String(myId.value) && !m.recalled) lastSelfId = m.id;
    }
    for (const m of messages.value) {
      if (m.time && (!lastTime || m.time - lastTime > 5 * 60 * 1000)) {
        rows.push({ key: 'd-' + m.id, divider: formatTime(m.time) });
      }
      if (m.time) lastTime = m.time;
      const self = myId.value != null && String(m.senderId) === String(myId.value);
      // 仅最后一条我方消息挂回执小字；发送新消息后 lastSelfId 变化 → 自动转「未听」
      const receipt = self && lastSelfId != null && String(m.id) === String(lastSelfId) ? heardLabel(lastSelfId) : null;
      rows.push({ key: 'm-' + m.id, msg: m, self, receipt });
    }
    return rows;
  });
  function heardLabel(lastSelfId) {
    if (peerMaxReadId.value == null) return '未听';
    try {
      return BigInt(String(peerMaxReadId.value)) >= BigInt(String(lastSelfId)) ? '已听' : '未听';
    } catch (e) {
      return '未听';
    }
  }

  // ---------- history & read ----------
  async function loadHistory() {
    if (!peerId.value || loading.value) return;
    loading.value = true;
    error.value = '';
    try {
      const list = await ImApi.listMessages(peerId.value, null, 30);
      messages.value = (list || []).map(normalize).filter(Boolean).sort(byId);
      loaded.value = true;
      markRead();
      refreshPeerRead();
      scrollToBottom(false);
    } catch (e) {
      error.value = e?.message || '留言读取失败';
    } finally {
      loading.value = false;
    }
  }
  function markRead() {
    if (!loaded.value || !peerId.value) return;
    const incoming = messages.value.filter(m => String(m.senderId) === String(peerId.value));
    const last = incoming[incoming.length - 1];
    if (!last || last.recalled) return;
    ImApi.readMessages(peerId.value, last.id).catch(() => {});
  }
  async function refreshPeerRead() {
    if (!peerId.value) return;
    try {
      const maxId = await ImApi.maxReadMessageId(peerId.value);
      peerMaxReadId.value = maxId == null ? null : String(maxId);
    } catch (e) { /* 静默：已听小字退化为「未听」 */ }
  }
  function appendMessage(message) {
    if (!message || message.id == null) return;
    if (messages.value.some(m => String(m.id) === String(message.id))) return;
    messages.value.push(message);
    messages.value.sort(byId);
    if (String(message.senderId) === String(peerId.value)) markRead();
    scrollToBottom(true);
  }
  function scrollToBottom(smooth = true) {
    nextTick(() => {
      const last = messages.value[messages.value.length - 1];
      if (!last) return;
      uni.pageScrollTo({
        selector: `#msg-${last.id}`,
        duration: smooth ? 150 : 0,
        fail: () => uni.pageScrollTo({ scrollTop: 9999999, duration: 0, fail: () => {} }),
      });
    });
  }

  // ---------- websocket receive ----------
  useWebSocket({
    onMessage: handleWsMessage,
  });
  function handleWsMessage(data) {
    if (!data || data.type !== 'im-notification') return;
    let notification = null;
    try {
      notification = typeof data.content === 'string' ? JSON.parse(data.content) : data.content;
    } catch (e) { return; }
    if (!notification || Number(notification.conversationType) !== 1) return; // PRIVATE
    const payload = notification.payload;
    const type = Number(notification.contentType);
    // RECEIPT(2200)：对端（中控）打开会话即已读 → 实时刷新「已听」小字，不是消息不入列表；
    // READ(2201)：自己多端的已读同步，同样不是消息。两者都不能落到 appendMessage。
    if (type === ImContentType.RECEIPT) {
      if (payload && payload.id != null && String(payload.senderId) === String(peerId.value)) {
        peerMaxReadId.value = String(payload.id);
      }
      return;
    }
    if (type === ImContentType.READ) return;
    if (!payload || payload.id == null) return;
    if (String(payload.senderId) !== String(peerId.value) && String(payload.receiverId) !== String(peerId.value)) return;
    appendMessage(normalize(payload));
  }

  // ---------- send text ----------
  async function sendText() {
    const text = draft.value.trim();
    if (!text || !peerId.value || sending.value) return;
    sending.value = true;
    uni.hideKeyboard();
    try {
      const raw = await ImApi.sendMessage(peerId.value, ImContentType.TEXT, JSON.stringify({ content: text }));
      draft.value = '';
      appendMessage(normalize(raw));
    } catch (e) {
      uni.showToast({ icon: 'none', title: e?.message || '发送失败，请重试' });
    } finally {
      sending.value = false;
    }
  }

  // ---------- voice record ----------
  // uni.getRecorderManager is app-global with no off(): bind callbacks once and
  // dispatch to the delegate of the active page, so re-entering chat works.
  let recorderManager = null;
  let recorderDelegate = null;
  let recordAborted = false;
  let recordTimer = null;
  function ensureRecorder() {
    if (recorderManager) return recorderManager;
    recorderManager = uni.getRecorderManager();
    recorderManager.onStart(() => recorderDelegate?.onStart?.());
    recorderManager.onStop((res) => recorderDelegate?.onStop?.(res));
    recorderManager.onError((err) => recorderDelegate?.onError?.(err));
    return recorderManager;
  }
  function startRecord() {
    if (!peerId.value || sending.value || recording.value) return;
    recordAborted = false;
    // 180000 = PRD P-28 语音家书单条上限 3 分钟（28 设计 §三）
    ensureRecorder().start({ format: 'mp3', duration: 180000 });
  }
  function finishRecord() {
    if (!recording.value) return;
    recorderManager?.stop();
  }
  function cancelRecord() {
    if (!recording.value) return;
    recordAborted = true;
    recorderManager?.stop();
  }
  async function sendVoice(filePath, duration, size) {
    if (!peerId.value || sending.value) return;
    sending.value = true;
    try {
      const url = await ImApi.uploadVoice(filePath);
      const raw = await ImApi.sendMessage(peerId.value, ImContentType.VOICE,
        JSON.stringify({ url, duration, size: size || 0 }));
      appendMessage(normalize(raw));
    } catch (e) {
      uni.showToast({ icon: 'none', title: e?.message || '语音发送失败' });
    } finally {
      sending.value = false;
    }
  }

  // ---------- voice play ----------
  let audio = null;
  function destroyAudio() {
    if (audio) { const ctx = audio; audio = null; ctx.destroy(); }
    playingId.value = null;
  }
  function togglePlay(message) {
    let url = message?.parsed?.url;
    if (!url) return;
    url = String(url).trim(); // 去前导空格（后端脏字符），避免被当本地路径 readFile 报错
    if (playingId.value != null && String(playingId.value) === String(message.id)) {
      destroyAudio();
      return;
    }
    destroyAudio();
    playingId.value = message.id;
    audio = uni.createInnerAudioContext();
    audio.obeyMuteSwitch = false; // iOS 静音键下仍出声
    // 微信小程序 InnerAudioContext.src 支持网络 URL、不支持本地路径：直接播 trim 后的网络地址，勿 downloadFile 到本地再播（无声）
    audio.src = url;
    const mid = String(message.id);
    const stopPlaying = () => {
      if (audio) { const ctx = audio; audio = null; ctx.destroy(); }
      if (String(playingId.value) === mid) playingId.value = null;
    };
    audio.onEnded(stopPlaying);
    audio.onStop(stopPlaying);
    audio.onError(() => { stopPlaying(); uni.showToast({ icon: 'none', title: '语音播放失败' }); });
    audio.play();
  }
  function voiceBubbleWidth(message) {
    const duration = Number(message?.parsed?.duration) || 1;
    return Math.min(200, 92 + duration * 4);
  }

  // ---------- keyboard follow (input bar rides above the soft keyboard) ----------
  let keyboardHandler = null;

  // ---------- lifecycle ----------
  onLoad((query) => {
    peerId.value = query.peerId ? String(query.peerId) : '';
    try { peerName.value = query.peerName ? decodeURIComponent(query.peerName) : ''; }
    catch (e) { peerName.value = query.peerName || ''; }
    if (!peerId.value || !$store('user')?.isLogin) {
      uni.showToast({ icon: 'none', title: '请先登录后再使用留言' });
      setTimeout(() => uni.navigateBack({ fail: () => uni.reLaunch({ url: '/pages/guard/device/list' }) }), 600);
      return;
    }
    recorderDelegate = {
      onStart: () => {
        recording.value = true;
        recordSeconds.value = 0;
        recordTimer = setInterval(() => { recordSeconds.value += 1; }, 1000);
      },
      onStop: (res) => {
        clearInterval(recordTimer);
        recordTimer = null;
        recording.value = false;
        if (recordAborted) { recordAborted = false; return; }
        const duration = Math.max(1, Math.round((res.duration || recordSeconds.value * 1000) / 1000));
        if (!res.tempFilePath) { uni.showToast({ icon: 'none', title: '录音失败，请重试' }); return; }
        if (duration < 1) { uni.showToast({ icon: 'none', title: '说话时间太短' }); return; }
        sendVoice(res.tempFilePath, duration, res.fileSize);
      },
      onError: () => {
        clearInterval(recordTimer);
        recordTimer = null;
        recording.value = false;
        uni.showToast({ icon: 'none', title: '录音失败，请检查麦克风权限' });
      },
    };
    ensureRecorder();
    keyboardHandler = (res) => { keyboardHeight.value = res.height || 0; };
    uni.onKeyboardHeightChange(keyboardHandler);
    loadHistory();
  });

  onUnmounted(() => {
    if (keyboardHandler) uni.offKeyboardHeightChange(keyboardHandler);
    keyboardHandler = null;
    recorderDelegate = null;
    recordAborted = false;
    clearInterval(recordTimer);
    recordTimer = null;
    destroyAudio();
  });
</script>

<style lang="scss">
  @import "@/sheep/guard/styles/page.scss";
  .im-list{padding:14px 14px calc(96px + env(safe-area-inset-bottom));min-height:calc(100vh - 48px);}
  .im-divider{text-align:center;font-size:11px;line-height:18px;color:#9FAAB3;margin:10px 0 2px;}
  .im-row{display:flex;align-items:flex-start;margin-top:12px;}
  .im-row-self{flex-direction:row-reverse;}
  .im-avatar{flex-shrink:0;width:36px;height:36px;line-height:36px;border-radius:50%;background:#E8F1E9;color:#246A54;font-size:14px;text-align:center;margin-top:4px;}
  .im-avatar-device{background:#DCEBDF;}
  .im-row:not(.im-row-self) .im-avatar{margin-right:10px;}
  .im-row-self .im-avatar{margin-left:10px;}
  .im-bubble{position:relative;max-width:72%;padding:10px 14px;border-radius:14px;font-size:15px;line-height:22px;word-break:break-all;}
  .im-bubble-text{background:#FFFFFF;border:1rpx solid #E3E9E0;color:#233B32;border-top-left-radius:4px;}
  .im-row-self .im-bubble-text{background:#246A54;border-color:#246A54;color:#FFFFFF;border-top-left-radius:14px;border-top-right-radius:4px;}
  .im-bubble-muted{background:transparent;color:#9FAAB3;font-size:13px;padding:4px 8px;}
  .im-bubble-voice{display:flex;align-items:center;gap:8px;background:#FFFFFF;border:1rpx solid #E3E9E0;border-top-left-radius:4px;min-height:42px;box-sizing:border-box;}
  .im-row-self .im-bubble-voice{flex-direction:row-reverse;background:#246A54;border-color:#246A54;border-top-left-radius:14px;border-top-right-radius:4px;}
  .im-voice-icon{display:flex;align-items:flex-end;gap:3px;height:16px;}
  .im-voice-bar{width:3px;height:8px;border-radius:2px;background:#8FB39E;}
  .im-row-self .im-voice-bar{background:#BFE0C8;}
  .im-voice-playing .im-voice-bar{animation:im-bar .9s ease-in-out infinite;}
  .im-voice-playing .im-voice-bar:nth-child(2){animation-delay:.2s;}
  .im-voice-playing .im-voice-bar:nth-child(3){animation-delay:.4s;}
  @keyframes im-bar{0%,100%{height:6px}50%{height:16px}}
  .im-voice-duration{font-size:14px;color:#3D5446;font-variant-numeric:tabular-nums;}
  .im-row-self .im-voice-duration{color:#FFFFFF;}
  .im-receipt{flex-shrink:0;align-self:flex-end;margin:0 6px 6px;font-size:10px;line-height:14px;color:#9FAAB3;}
  .im-row-self .im-receipt{margin:0 10px 6px 0;}
  .im-row:not(.im-row-self) .im-receipt{display:none;}
  .im-input-bar{position:fixed;left:0;right:0;bottom:0;z-index:80;display:flex;align-items:center;gap:8px;padding:8px 12px calc(8px + env(safe-area-inset-bottom));background:#FFFFFF;border-top:1rpx solid #E5EAE2;box-shadow:0 -4px 20px rgba(35,59,50,.05);}
  .im-input-wrap{flex:1;min-width:0;}
  .im-input{width:100%;height:38px;line-height:38px;background:#F1F5EF;border-radius:10px;padding:0 12px;font-size:15px;}
  .im-voice-btn{flex-shrink:0;height:38px;line-height:38px;padding:0 12px;border:1rpx solid #CDDDC8;border-radius:10px;font-size:13px;color:#246A54;background:#E8F1E9;}
  .im-voice-btn-recording{background:#BC6757;border-color:#BC6757;color:#FFFFFF;}
  .im-send{flex-shrink:0;height:38px;line-height:38px;padding:0 16px;border-radius:10px;background:#246A54;color:#FFFFFF;font-size:15px;font-weight:500;}
  .im-send-disabled{background:#E8F1E9;color:#8B9890;}
  .im-record-mask{position:fixed;left:0;top:0;right:0;bottom:0;z-index:70;background:rgba(35,59,50,.55);display:flex;align-items:center;justify-content:center;}
  .im-record-panel{width:220px;background:rgba(255,255,255,.96);border-radius:16px;padding:22px 16px;display:flex;flex-direction:column;align-items:center;}
  .im-record-waves{display:flex;align-items:flex-end;gap:4px;height:26px;margin-bottom:2px;}
  .im-record-waves .im-voice-bar{width:4px;background:#246A54;animation:im-bar .9s ease-in-out infinite;}
  .im-record-waves .im-voice-bar:nth-child(2){animation-delay:.15s;}
  .im-record-waves .im-voice-bar:nth-child(3){animation-delay:.3s;}
  .im-record-waves .im-voice-bar:nth-child(4){animation-delay:.45s;}
  .im-record-waves .im-voice-bar:nth-child(5){animation-delay:.6s;}
  .im-record-seconds{font-size:22px;color:#246A54;font-weight:600;margin:6px 0 4px;font-variant-numeric:tabular-nums;}
  .im-record-tip{font-size:13px;color:#3D5446;}
  .im-record-cancel{height:36px;line-height:36px;padding:0 22px;border-radius:999px;border:1rpx solid #D9E0D8;color:#6D7D74;font-size:14px;background:#FFFFFF;margin-top:14px;}
</style>
