<template>
  <s-layout
    menuScope="guard"
    :onShareAppMessage="false"
    navbar="normal"
    color="#233B32"
    navbarBackgroundColor="#F6F7F3"
    :bgStyle="{ color: '#F6F7F3' }"
    :title="peerName || '语音家书'"
  >
    <view class="frame-chat">
      <MessageList
        v-if="peerId"
        ref="messageListRef"
        :peer-id="peerId"
        :my-id="myId"
        :peer-name="peerName"
        :peer-max-read-id="peerMaxReadId"
        @item-longpress="onItemLongpress"
      >
        <template #bottom>
          <message-input
            v-model="chat.msg"
            :tools-mode="chat.toolsMode"
            :recording="recording"
            :sending="sending"
            @on-tools="onTools"
            @send-message="onSendMessage"
            @voice-start="startRecord"
            @voice-end="finishRecord"
            @voice-cancel="cancelRecord"
          />
        </template>
      </MessageList>

      <tools-popup
        :show-tools="chat.showTools"
        :tools-mode="chat.toolsMode"
        @close="handleToolsClose"
        @on-emoji="onEmoji"
        @image-select="onSelect"
        @voip-call="onVoipCall"
      >
        <message-input
          v-if="chat.showTools"
          v-model="chat.msg"
          :allow-voice="false"
          :tools-mode="chat.toolsMode"
          :recording="recording"
          :sending="sending"
          @on-tools="onTools"
          @send-message="onSendMessage"
        />
      </tools-popup>

      <!-- 录音蒙层（180s 上限，PRD P-28） -->
      <view v-if="recording" class="record-mask" @touchmove.stop.prevent>
        <view class="record-panel">
          <view class="record-waves"><view class="wave-bar" /><view class="wave-bar" /><view class="wave-bar" /><view class="wave-bar" /><view class="wave-bar" /></view>
          <text class="record-seconds">{{ recordSeconds }} 秒</text>
          <text class="record-tip">松开发送</text>
          <button class="ss-reset-button record-cancel" @tap="cancelRecord">取消录音</button>
        </view>
      </view>
    </view>
  </s-layout>
</template>

<script setup>
  // 语音家书 · 私聊页（2026-11-16 需求 18：复制 pages/chat 客服框架到 guard 域，对接 IM 私聊。
  // 后端零复制——friend/list、private/list(游标)、private/send、read、max-read-message-id、
  // /infra/ws 全部调现有接口；IMAGE=102 后端枚举已有。语音录制/已听回执/WS 分流融合自 guard/im/chat.vue）。
  import { computed, onUnmounted, reactive, ref } from 'vue';
  import { onLoad } from '@dcloudio/uni-app';
  import $store from '@/sheep/store';
  import ImApi from '@/sheep/api/im';
  import VoipApi from '@/sheep/api/guard/voip';
  import { useWebSocket } from './util/useWebSocket';
  import { ImContentType, ImConversationType, ImWsNotificationType } from './util/constants';
  import MessageList from './components/messageList.vue';
  import MessageInput from './components/messageInput.vue';
  import ToolsPopup from './components/toolsPopup.vue';

  const peerId = ref('');
  const peerName = ref('');
  const myId = computed(() => $store('user')?.userInfo?.id ?? null);
  const peerMaxReadId = ref(null);
  const messageListRef = ref();
  const sending = ref(false);
  const recording = ref(false);
  const recordSeconds = ref(0);
  const chat = reactive({ msg: '', showTools: false, toolsMode: '' });

  function toast(title) { uni.showToast({ icon: 'none', title }); }

  // ---------- 发送：文字 / 图片 / 语音（全部走 ImApi.sendMessage） ----------
  async function onSendMessage() {
    const text = chat.msg.trim();
    if (!text || !peerId.value || sending.value) return;
    sending.value = true;
    uni.hideKeyboard();
    try {
      const raw = await ImApi.sendMessage(peerId.value, ImContentType.TEXT, JSON.stringify({ content: text }));
      chat.msg = '';
      messageListRef.value?.refreshMessageList(raw);
    } catch (e) { toast(e?.message || '发送失败，请重试'); }
    finally { sending.value = false; handleToolsClose(); }
  }
  async function onSelect({ type, data }) {
    if (type !== 'image' || !peerId.value || sending.value) return;
    sending.value = true;
    try {
      const url = await ImApi.uploadImage(data.tempFiles[0].path);
      const raw = await ImApi.sendMessage(peerId.value, ImContentType.IMAGE, JSON.stringify({ url }));
      messageListRef.value?.refreshMessageList(raw);
      handleToolsClose();
    } catch (e) { toast(e?.message || '图片发送失败'); }
    finally { sending.value = false; }
  }
  async function sendVoice(filePath, duration, size) {
    if (!peerId.value || sending.value) return;
    sending.value = true;
    try {
      const url = await ImApi.uploadVoice(filePath);
      const raw = await ImApi.sendMessage(peerId.value, ImContentType.VOICE, JSON.stringify({ url, duration, size: size || 0 }));
      messageListRef.value?.refreshMessageList(raw);
    } catch (e) { toast(e?.message || '语音发送失败'); }
    finally { sending.value = false; }
  }

  // ---------- 工具栏 ----------
  function handleToolsClose() { chat.showTools = false; chat.toolsMode = ''; }
  function onEmoji(symbol) { chat.msg += symbol; }
  function onTools(mode) {
    if (chat.showTools && chat.toolsMode === mode) { handleToolsClose(); return; }
    uni.hideKeyboard();
    chat.toolsMode = mode;
    chat.showTools = true;
  }

  // ---------- VOIP 语音通话（2026-11-23 E1 主入口：+ 面板「语音通话」→ call.vue 全流程） ----------
  // 会话对端是中控影子会员：device/list 带 peerId（guard 侧 iot+im 反解），按 peerId 精确映射
  // hubDeviceId/sn；未匹配/未注册时 toast 提示，不动家书消息逻辑本身。
  async function onVoipCall() {
    handleToolsClose();
    if (!peerId.value) return;
    try {
      const list = await VoipApi.deviceList();
      const hub = (list || []).find((row) => String(row.peerId) === String(peerId.value));
      if (!hub || !hub.hubDeviceId) { toast('该会话暂不支持通话'); return; }
      if (!hub.registered || !hub.sn) { toast('设备暂未开通通话'); return; }
      uni.navigateTo({
        url: `/pages/guard/voip/call?hubDeviceId=${hub.hubDeviceId}&sn=${hub.sn}&peerName=${encodeURIComponent(peerName.value || hub.name || '')}`,
      });
    } catch (e) {
      toast(e?.message || '通话服务暂不可用');
    }
  }

  // ---------- WS 接收（im-notification 帧分流：私聊消息 / RECEIPT 已听 / READ 忽略） ----------
  useWebSocket({ onMessage: handleWsMessage });
  function handleWsMessage(data) {
    if (!data || data.type !== ImWsNotificationType) return;
    let notification = null;
    try { notification = typeof data.content === 'string' ? JSON.parse(data.content) : data.content; }
    catch (e) { return; }
    if (!notification || Number(notification.conversationType) !== ImConversationType.PRIVATE) return;
    const payload = notification.payload;
    const type = Number(notification.contentType);
    if (type === ImContentType.RECEIPT) {
      if (payload && payload.id != null && String(payload.senderId) === String(peerId.value)) {
        peerMaxReadId.value = String(payload.id);
      }
      return;
    }
    if (type === ImContentType.READ) return;
    if (!payload || payload.id == null) return;
    if (String(payload.senderId) !== String(peerId.value) && String(payload.receiverId) !== String(peerId.value)) return;
    if (type === ImContentType.RECALL) {
      // 撤回事件（2101 事件行）：content.messageId 指向被撤回的原消息 → 本地置撤回态，事件行不 append
      let content = null;
      try { content = typeof payload.content === 'string' ? JSON.parse(payload.content) : payload.content; }
      catch (e) { content = null; }
      if (content && content.messageId != null) {
        messageListRef.value?.markMessageRecalled(String(content.messageId));
      }
      return;
    }
    messageListRef.value?.refreshMessageList(payload);
  }
  async function refreshPeerRead() {
    if (!peerId.value) return;
    try {
      const maxId = await ImApi.maxReadMessageId(peerId.value);
      peerMaxReadId.value = maxId == null ? null : String(maxId);
    } catch (e) { /* 静默：已听小字退化为「未听」 */ }
  }

  // ---------- 长按消息：撤回 / 删除（2026-11-17 需求 18 补充） ----------
  const RECALL_WINDOW_MS = 5 * 60 * 1000; // 与后端 im.message.recall-timeout-minutes 默认值对齐
  function onItemLongpress(message) {
    if (!message || message.id == null) return;
    if (message.status != null && message.status !== 0) return; // 已撤回的不再弹操作
    const isSelf = myId.value != null && String(message.senderId) === String(myId.value);
    const inRecallWindow = () => {
      if (!message.sendTime) return false;
      const sentAt = new Date(String(message.sendTime).replace(/-/g, '/')).getTime(); // iOS 日期兼容
      return !isNaN(sentAt) && Date.now() - sentAt <= RECALL_WINDOW_MS;
    };
    // 删除项文案自带「双方都看不到」提示，点击直接执行，不再二次确认
    const actions = isSelf && inRecallWindow() ? ['撤回', '删除（双方都看不到）'] : ['删除（双方都看不到）'];
    uni.showActionSheet({
      itemList: actions,
      success: (res) => {
        const action = actions[res.tapIndex];
        if (action === '撤回') doRecall(message);
        else doDelete(message);
      },
    });
  }
  async function doRecall(message) {
    try {
      await ImApi.recallMessage(message.id);
      messageListRef.value?.markMessageRecalled(String(message.id));
    } catch (e) { toast(e?.message || '撤回失败'); }
  }
  async function doDelete(message) {
    try {
      await ImApi.deleteMessage(message.id);
      messageListRef.value?.removeMessage(String(message.id));
    } catch (e) { toast(e?.message || '删除失败'); }
  }

  // ---------- 语音录制（uni.getRecorderManager 全局单例，delegate 分发到当前页） ----------
  let recorderManager = null;
  let recorderDelegate = null;
  let recordAborted = false;
  let recordTimer = null;
  let userReleased = false; // 分段判定：用户松手=true，到点自动停=false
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
    ensureRecorder().start({ format: 'mp3', duration: 180000 }); // PRD P-28 单条 3 分钟
  }
  function finishRecord() { if (recording.value) { userReleased = true; recorderManager?.stop(); } }
  function cancelRecord() { if (recording.value) { recordAborted = true; recorderManager?.stop(); } }

  // ---------- 生命周期 ----------
  onLoad((query) => {
    peerId.value = query.peerId ? String(query.peerId) : '';
    try { peerName.value = query.peerName ? decodeURIComponent(query.peerName) : ''; }
    catch (e) { peerName.value = query.peerName || ''; }
    if (!peerId.value || !$store('user')?.isLogin) {
      toast('请先登录后再使用语音家书');
      setTimeout(() => uni.navigateBack({ fail: () => uni.reLaunch({ url: '/pages/guard/device/list' }) }), 600);
      return;
    }
    recorderDelegate = {
      onStart: () => {
        recording.value = true;
        userReleased = false;
        recordSeconds.value = 0;
        recordTimer = setInterval(() => { recordSeconds.value += 1; }, 1000);
      },
      onStop: (res) => {
        clearInterval(recordTimer); recordTimer = null;
        if (recordAborted) { recordAborted = false; recording.value = false; return; }
        const duration = Math.max(1, Math.round((res.duration || recordSeconds.value * 1000) / 1000));
        if (!res.tempFilePath) { recording.value = false; toast('录音失败，请重试'); return; }
        if (duration < 1) { recording.value = false; toast('说话时间太短'); return; }
        sendVoice(res.tempFilePath, duration, res.fileSize);
        // PRD 25.9：单条 ≤3 分钟，超长自动分段并提示——到点自动停（非用户松手）时发完本段立即续录；
        // 分段间隙 recording 保持 true（蒙层不闪、秒数由 onStart 重置），用户间隙松手则不再续录
        if (!userReleased && (res.duration || 0) >= 170000) {
          toast('语音较长，已自动分段');
          setTimeout(() => {
            if (!recording.value || userReleased) { recording.value = false; return; }
            ensureRecorder().start({ format: 'mp3', duration: 180000 });
          }, 300);
        } else {
          recording.value = false;
        }
      },
      onError: () => {
        clearInterval(recordTimer); recordTimer = null; recording.value = false;
        toast('录音失败，请检查麦克风权限');
      },
    };
    ensureRecorder();
    refreshPeerRead();
  });

  onUnmounted(() => {
    recorderDelegate = null;
    recordAborted = false;
    if (recording.value) recorderManager?.stop(); // 分段间隙退出：按已录内容正常送达
    recording.value = false;
    clearInterval(recordTimer);
    recordTimer = null;
  });
</script>

<style lang="scss" scoped>
  .frame-chat { background: #F6F7F3; min-height: calc(100vh - 48px); }
  .record-mask {
    position: fixed; left: 0; top: 0; right: 0; bottom: 0; z-index: 70;
    background: rgba(35, 59, 50, .55); display: flex; align-items: center; justify-content: center;
  }
  .record-panel {
    width: 232px; background: #FFFFFF; border-radius: 20px; padding: 24px 16px 16px;
    display: flex; flex-direction: column; align-items: center;
  }
  .record-waves { display: flex; align-items: flex-end; gap: 4px; height: 26px; margin-bottom: 2px; }
  .wave-bar { width: 4px; height: 8px; border-radius: 2px; background: #246A54; animation: wave .9s ease-in-out infinite; }
  .wave-bar:nth-child(2) { animation-delay: .15s; }
  .wave-bar:nth-child(3) { animation-delay: .3s; }
  .wave-bar:nth-child(4) { animation-delay: .45s; }
  .wave-bar:nth-child(5) { animation-delay: .6s; }
  @keyframes wave { 0%, 100% { height: 6px; } 50% { height: 22px; } }
  .record-seconds { font-size: 22px; color: #246A54; font-weight: 600; margin: 6px 0 4px; font-variant-numeric: tabular-nums; }
  .record-tip { font-size: 13px; color: #3D5446; }
  .record-panel .record-cancel {
    width: 100%; min-height: 44px; padding: 0 12px; border-radius: 12px;
    color: #784A38; font-size: 14px; background: #F7EEE9; margin-top: 16px;
  }
</style>
