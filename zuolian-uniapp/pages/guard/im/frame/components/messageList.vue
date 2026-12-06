<template>
  <!-- 聊天列表：scroll-view 整体倒置（newest-first 数组，index 0 显示在底部） -->
  <scroll-view
    :scroll-top="scroll.top"
    class="chat-scroll-view"
    scroll-y
    :refresher-enabled="false"
    @scroll="onScroll"
    @scrolltolower="loadMoreHistory"
    style="transform: scaleY(-1)"
  >
    <view class="message-container">
      <view v-if="isLoading" class="loading-more" style="transform: scaleY(-1)"><text>加载中...</text></view>
      <view class="message-list">
        <view
          v-for="(item, index) in messageList"
          :key="item.id"
          class="message-item"
          style="transform: scaleY(-1)"
        >
          <MessageListItem
            :message="item"
            :message-index="index"
            :message-list="messageList"
            :my-id="myId"
            :peer-name="peerName"
            :peer-max-read-id="peerMaxReadId"
            :last-self-id="lastSelfId"
            @longpress="onItemLongpress"
          />
        </view>
      </view>
    </view>
  </scroll-view>

  <!-- 底部输入框（su-fixed 贴底） -->
  <su-fixed bottom>
    <view v-if="showTip" class="back-top ss-flex ss-row-center ss-m-b-10" @tap="scrollToTop">
      <text class="back-top-item ss-flex ss-row-center">{{ showNewMessageTip ? '有新消息' : '回到底部' }}</text>
    </view>
    <slot name="bottom"></slot>
  </su-fixed>
</template>

<script setup>
  // 语音家书 · 消息列表（复制 pages/chat/messageList 改造：KeFu 页码分页 → IM maxId 游标分页，
  // 新增已读上报 markRead / lastSelfId 计算；倒置滚动/加载更多/新消息提示/键盘自适应保留）。
  import MessageListItem from './messageListItem.vue';
  import { onMounted, reactive, ref, computed } from 'vue';
  import ImApi from '@/sheep/api/im';
  import { ImContentType } from '../util/constants';
  import { isEmpty } from '@/sheep/helper/utils';
  import sheep from '@/sheep';

  const props = defineProps({
    peerId: { type: [String, Number], default: '' },
    myId: { type: [String, Number], default: null },
    peerName: { type: String, default: '' },
    peerMaxReadId: { type: [String, Number], default: null },
  });
  const emit = defineEmits(['itemLongpress']);

  // 长按消息：气泡上抛 → 转发给页面（撤回/删除 action sheet 由 index.vue 统一处理）
  function onItemLongpress(message) {
    emit('itemLongpress', message);
  }

  const { safeAreaInsets } = sheep.$platform.device;
  const safeAreaInsetsBottom = safeAreaInsets.bottom + 'px';
  const messageList = ref([]); // newest-first
  const showTip = ref(false);
  const showNewMessageTip = ref(false);
  const isLoading = ref(false);
  const hasMore = ref(true);
  const keyboardHeight = ref(0);
  const scroll = ref({ top: 0, oldTop: 0 });
  const queryParams = reactive({ maxId: undefined, limit: 20 });

  const chatScrollHeight = computed(() => {
    const baseHeight = 'calc(100vh - 150px - ' + safeAreaInsetsBottom + ')';
    if (keyboardHeight.value > 0) return `calc(${baseHeight} - ${keyboardHeight.value}px)`;
    return baseHeight;
  });

  // 最新一条我方非撤回消息 id（newest-first，首个 self 即最新）→ 已听小字挂点
  const lastSelfId = computed(() => {
    for (const m of messageList.value) {
      if (props.myId != null && String(m.senderId) === String(props.myId)
        && !(m.status != null && m.status !== 0)) return m.id;
    }
    return null;
  });

  function isRecalled(m) { return m.status != null && m.status !== 0; }

  // 已读上报：把对方最新一条消息标记已读（触发对端 RECEIPT）
  function markRead() {
    if (!props.peerId) return;
    const incoming = messageList.value.filter(m => String(m.senderId) === String(props.peerId) && !isRecalled(m));
    const last = incoming[0];
    if (last) ImApi.readMessages(props.peerId, last.id).catch(() => {});
  }

  // IM 游标分页：listMessages(peerId, maxId, limit) 返回 newest→older
  const getMessageList = async () => {
    if (!props.peerId) return;
    isLoading.value = true;
    try {
      const data = await ImApi.listMessages(props.peerId, queryParams.maxId, queryParams.limit);
      if (isEmpty(data)) { hasMore.value = false; return; }
      // 撤回 2101 事件行不入列表（被撤回的原消息已带 status，渲染「消息已撤回」气泡）；
      // 游标与 hasMore 仍按原始 data 计算
      const rows = data.filter(m => Number(m.type) !== ImContentType.RECALL);
      if (queryParams.maxId) {
        // 加载更多历史（更旧）→ 追加数组末尾（倒置后在顶部）
        if (data.length < queryParams.limit) hasMore.value = false;
        const history = rows.filter(m => !messageList.value.some(e => String(e.id) === String(m.id)));
        if (history.length) messageList.value = [...messageList.value, ...history];
      } else {
        // 首次加载
        messageList.value = rows;
        if (data.length < queryParams.limit) hasMore.value = false;
        markRead();
      }
      // 游标推进到本批最旧一条
      queryParams.maxId = String(data[data.length - 1].id);
    } finally {
      isLoading.value = false;
    }
  };

  const loadMoreHistory = async () => {
    if (isLoading.value || !hasMore.value || !queryParams.maxId) return;
    await getMessageList();
  };

  // 刷新：带 message=新消息（WS/发送）去重 unshift；无参=重拉首页
  const refreshMessageList = async (message = undefined) => {
    if (message !== undefined && message != null && message.id != null) {
      if (!messageList.value.some(m => String(m.id) === String(message.id))) {
        messageList.value.unshift(message);
      }
      if (String(message.senderId) === String(props.peerId)) markRead();
      showNewMessageTip.value = true;
      scrollToTop();
    } else {
      queryParams.maxId = undefined;
      hasMore.value = true;
      await getMessageList();
      scrollToTop();
    }
  };

  const scrollToTop = () => {
    scroll.value.top = scroll.value.oldTop;
    setTimeout(() => { scroll.value.top = 0; }, 200);
    showTip.value = false;
    showNewMessageTip.value = false;
  };

  const setKeyboardHeight = (height) => {
    keyboardHeight.value = height;
    if (height > 0) scrollToTop();
  };

  const onScroll = (e) => {
    const { scrollTop } = e.detail;
    scroll.value.oldTop = scrollTop;
    showTip.value = scrollTop > 100;
  };

  const setupKeyboardListeners = () => {
    // #ifdef MP-WEIXIN
    uni.onKeyboardHeightChange((res) => setKeyboardHeight(res.height));
    // #endif
    // #ifdef H5
    window.addEventListener('resize', () => {
      const el = document.activeElement;
      if (el && (el.tagName === 'INPUT' || el.tagName === 'TEXTAREA')) {
        const vh = window.visualViewport ? window.visualViewport.height : window.innerHeight;
        const kh = window.innerHeight - vh;
        setKeyboardHeight(kh > 0 ? kh : 0);
      } else {
        setKeyboardHeight(0);
      }
    });
    // #endif
  };

  // 撤回：把对应消息置撤回态（status=2 → 系统气泡「消息已撤回」；lastSelfId 已自动跳过撤回行）
  function markMessageRecalled(messageId) {
    const row = messageList.value.find(m => String(m.id) === String(messageId));
    if (row) row.status = 2;
  }

  // 删除：从列表移除（后端逻辑删，双方下次查询都看不到）
  function removeMessage(messageId) {
    messageList.value = messageList.value.filter(m => String(m.id) !== String(messageId));
  }

  defineExpose({ getMessageList, refreshMessageList, markRead, markMessageRecalled, removeMessage });

  onMounted(() => {
    scroll.value = { top: 0, oldTop: 0 };
    getMessageList();
    setupKeyboardListeners();
  });
</script>

<style lang="scss" scoped>
  .chat-scroll-view {
    height: v-bind(chatScrollHeight);
    width: 100%; position: relative; background-color: #F6F7F3; z-index: 1;
  }
  .message-container {
    width: 100%; min-height: v-bind(chatScrollHeight);
    display: flex; flex-direction: column; justify-content: flex-end;
  }
  .message-list { width: 100%; display: flex; flex-direction: column; padding-bottom: 20px; }
  .message-item { margin-bottom: 10px; }
  .loading-more {
    width: 100%; height: 40px; display: flex; justify-content: center; align-items: center;
    color: #999; font-size: 14px;
  }
  .back-top {
    .back-top-item {
      height: 30px; width: 100px; background-color: #fff; border-radius: 30px;
      box-shadow: 0 2px 4px rgba(0, 0, 0, 0.1); font-size: 13px; color: #246A54;
    }
  }
</style>
