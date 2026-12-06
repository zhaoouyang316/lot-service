<template>
  <view class="chat-box">
    <view class="message-item ss-flex-col scroll-item">
      <view class="ss-flex ss-row-center ss-col-center">
        <!-- 系统气泡：成为好友 / 撤回 -->
        <view v-if="isSystem" class="system-message">{{ systemText }}</view>
        <!-- 日期分隔（按 sendTime 相邻间隔判定） -->
        <view v-if="!isSystem && showTime(message, messageIndex)" class="date-message">
          {{ formatTime(message.sendTime) }}
        </view>
      </view>

      <view v-if="!isSystem" class="ss-flex ss-col-top" :class="[self ? 'ss-row-right' : 'ss-row-left']" @longpress="onLongpress">
        <!-- 对方头像：守护对象名首字（device 影子无头像）；有 senderAvatar 则用图 -->
        <view v-if="!self" class="chat-avatar ss-m-r-24 avatar-peer">
          <image v-if="message.senderAvatar" class="avatar-img" :src="message.senderAvatar" mode="aspectFill" />
          <text v-else>{{ peerInitial }}</text>
        </view>

        <!-- 文本：mp-html 富文本 + 表情贴图替换 -->
        <template v-if="message.type === ImContentType.TEXT">
          <view class="message-box" :class="{ self }">
            <mp-html :content="processedContent" :domain="sheep.$url.cdn('')" lazy-load />
          </view>
        </template>
        <!-- 图片 -->
        <template v-else-if="message.type === ImContentType.IMAGE">
          <view class="message-box" :class="{ self }" :style="{ width: '200rpx' }">
            <su-image
              class="message-img"
              isPreview
              :previewList="[picUrl]"
              :current="0"
              :src="picUrl"
              :height="200"
              :width="200"
              mode="aspectFill"
            />
          </view>
        </template>
        <!-- 语音：波形 + 时长，点击播放（模块级单例互斥） -->
        <template v-else-if="message.type === ImContentType.VOICE">
          <view
            class="message-box voice-box"
            :class="{ self, 'voice-playing': playState.id === String(message.id) }"
            :style="{ minWidth: voiceBubbleWidth + 'px' }"
            @tap="togglePlay"
          >
            <view class="voice-icon"><view class="voice-bar" /><view class="voice-bar" /><view class="voice-bar" /></view>
            <text class="voice-duration">{{ parsed.duration || 1 }}″</text>
          </view>
        </template>
        <!-- 其它类型占位 -->
        <template v-else>
          <view class="message-box muted" :class="{ self }">{{ typeName }}</view>
        </template>

        <!-- 我方头像 -->
        <view v-if="self" class="chat-avatar ss-m-l-24 avatar-self">
          <image v-if="userInfo.avatar" class="avatar-img" :src="userInfo.avatar" mode="aspectFill" />
          <text v-else>我</text>
        </view>
      </view>

      <!-- 已听/未听小字：仅最后一条我方消息（28 设计 §三） -->
      <view v-if="self && !isSystem && String(message.id) === String(lastSelfId)" class="receipt-row">
        <text class="receipt-text">{{ heardLabel }}</text>
      </view>
    </view>
  </view>
</template>

<script>
  // 模块级共享播放状态：同一私聊页所有语音气泡互斥（A 播放时 B 停止动画）。
  // 放在普通 <script>（模块作用域仅执行一次），而非 <script setup>（每实例独立）。
  import { reactive } from 'vue';
  const playState = reactive({ id: null });
  let audio = null;
  function destroyAudio() {
    if (audio) { const ctx = audio; audio = null; ctx.destroy(); }
    playState.id = null;
  }
  let playbackAttempt = 0;
  function playVoice(id, rawUrl, messageDuration) {
    const url = typeof rawUrl === 'string' ? rawUrl.trim() : '';
    const protocol = url.match(/^([a-z][a-z\d+.-]*):/i)?.[1]?.toLowerCase();
    const host = url.match(/^https?:\/\/(?:[^/?#\s]*@)?([a-z\d.-]+(?::\d+)?)(?=[/?#]|$)/i)?.[1];
    const attempt = ++playbackAttempt;
    const started = Date.now();
    const log = (stage, details = {}) => {
      console.log('[voice] ' + stage, JSON.stringify({
        attempt, elapsedMs: Date.now() - started, ...details,
      }));
    };
    log('tap', { protocol, host, source: url ? (host ? 'network' : 'other') : 'missing',
      trimmed: typeof rawUrl === 'string' && rawUrl !== url, messageDuration });
    if (!url) {
      log('missing-source');
      return;
    }
    if (playState.id === id) {
      log('tap-stop');
      destroyAudio();
      return;
    }
    destroyAudio();
    playState.id = id;
    let ctx;
    const fail = (stage, error) => {
      const errMsg = String(error?.errMsg || error?.message || '').split(/[?#]/, 1)[0]
        .replace(/[a-z][a-z\d+.-]*:\/\/[^\s"'<>]+/gi, '[音频地址]').slice(0, 240);
      log(stage, { errCode: error?.errCode, errMsg });
      destroyAudio();
      uni.showToast({ icon: 'none', title: '语音播放失败' });
    };
    try {
      ctx = uni.createInnerAudioContext();
      audio = ctx;
      ctx.obeyMuteSwitch = false;
      const onActive = (stage, details) => {
        if (audio === ctx) log(stage, details);
      };
      let firstProgress = true;
      ctx.onCanplay(() => onActive('canplay', { duration: ctx.duration }));
      ctx.onPlay(() => onActive('playing', { duration: ctx.duration }));
      ctx.onWaiting(() => onActive('waiting'));
      ctx.onTimeUpdate(() => {
        if (audio !== ctx || !firstProgress || !(ctx.currentTime > 0)) return;
        firstProgress = false;
        log('first-progress', { currentTime: ctx.currentTime, duration: ctx.duration });
      });
      ctx.onEnded(() => {
        if (audio !== ctx) return;
        log('ended');
        destroyAudio();
      });
      ctx.onStop(() => {
        if (audio !== ctx) return;
        log('stopped');
        destroyAudio();
      });
      ctx.onError((error) => {
        if (audio === ctx) fail('onError', error);
      });
      log('play-request');
      ctx.src = url;
      if (audio === ctx) ctx.play();
    } catch (error) {
      if (!ctx || audio === ctx) fail('play-exception', error);
    }
  }
</script>

<script setup>
  // 语音家书 · 消息气泡（复制 pages/chat/messageListItem 改造：KeFu→IM 类型、senderType→self、
  // 新增语音播放/已听小字/守护首字头像；商品订单卡片裁掉）。原 pages/chat 不动。
  import { computed } from 'vue';
  import dayjs from 'dayjs';
  import { ImContentType } from '../util/constants';
  import { emojiList } from '../util/emoji';
  import sheep from '@/sheep';
  import { jsonParse } from '@/sheep/helper/utils';

  const props = defineProps({
    message: { type: Object, default: () => ({}) },
    messageIndex: { type: Number, default: 0 },
    messageList: { type: Array, default: () => [] },
    myId: { type: [String, Number], default: null },
    peerName: { type: String, default: '' },
    peerMaxReadId: { type: [String, Number], default: null },
    lastSelfId: { type: [String, Number], default: null },
  });
  const emit = defineEmits(['longpress']);

  // 长按消息：上抛给列表 → 页面（action sheet 由 frame/index.vue 统一处理；已撤回/系统气泡不触发）
  function onLongpress() {
    emit('longpress', props.message);
  }

  const parsed = computed(() => jsonParse(props.message.content) || {});
  const self = computed(() => props.myId != null && String(props.message.senderId) === String(props.myId));
  const peerInitial = computed(() => (props.peerName || '守护').trim().charAt(0));
  const userInfo = computed(() => sheep.$store('user').userInfo || {});
  const picUrl = computed(() => sheep.$url.cdn(parsed.value.url || parsed.value.picUrl || ''));
  const isSystem = computed(() =>
    props.message.type === ImContentType.FRIEND_ADD || (props.message.status != null && props.message.status !== 0));
  const systemText = computed(() => {
    if (props.message.status != null && props.message.status !== 0) return '消息已撤回';
    if (props.message.type === ImContentType.FRIEND_ADD) return '已成为好友，可以互发语音家书了';
    return '';
  });
  const typeName = computed(() => {
    const t = props.message.type;
    if (t === ImContentType.RTC_CALL_START || t === ImContentType.RTC_CALL_END) return '[语音通话]';
    if (t === ImContentType.VIDEO) return '[视频]';
    if (t === ImContentType.FILE) return '[文件]';
    return '暂不支持的消息类型';
  });
  const heardLabel = computed(() => {
    if (props.peerMaxReadId == null || props.lastSelfId == null) return '未听';
    try {
      return BigInt(String(props.peerMaxReadId)) >= BigInt(String(props.lastSelfId)) ? '已听' : '未听';
    } catch (e) { return '未听'; }
  });
  const voiceBubbleWidth = computed(() => Math.min(200, 92 + (Number(parsed.value.duration) || 1) * 4));

  // 日期分隔：与上一条（更旧）消息的相对时间不同则显示
  const showTime = computed(() => (item, index) => {
    const prev = props.messageList[index + 1];
    if (!prev) return false;
    return dayjs(prev.sendTime).fromNow() !== dayjs(item.sendTime).fromNow();
  });
  function pad(n) { return n < 10 ? '0' + n : '' + n; }
  function formatTime(value) {
    if (value == null) return '';
    const date = typeof value === 'number' ? new Date(value) : new Date(String(value).replace(/-/g, '/'));
    if (isNaN(date.getTime())) return '';
    const now = new Date();
    const hm = pad(date.getHours()) + ':' + pad(date.getMinutes());
    if (date.toDateString() === now.toDateString()) return hm;
    const y = new Date(now); y.setDate(now.getDate() - 1);
    if (date.toDateString() === y.toDateString()) return '昨天 ' + hm;
    if (date.getFullYear() === now.getFullYear()) return (date.getMonth() + 1) + '月' + date.getDate() + '日 ' + hm;
    return date.getFullYear() + '年' + (date.getMonth() + 1) + '月' + date.getDate() + '日 ' + hm;
  }

  // 表情贴图替换（[name] → img），与原客服框架一致
  const emojiMap = computed(() => {
    const map = new Map();
    emojiList.forEach((e) => map.set(e.name, e.file));
    return map;
  });
  function replaceEmoji(data) {
    if (typeof data !== 'string') return data;
    const names = data.match(/\[(.+?)]/g);
    if (!names) return data;
    let out = data;
    names.forEach((item) => {
      const file = emojiMap.value.get(item);
      if (file) {
        out = out.replace(item,
          `<img class="chat-img" style="width:24px;height:24px;margin:0 3px;vertical-align:middle;" src="${sheep.$url.cdn('/static/img/chat/emoji/' + file)}"/>`);
      }
    });
    return out;
  }
  const processedContent = computed(() => {
    if (props.message.type === ImContentType.TEXT) {
      return replaceEmoji(parsed.value.content || props.message.content || '');
    }
    return props.message.content || '';
  });

  // ---------- 语音播放（调用模块级 playVoice，跨气泡互斥） ----------
  function togglePlay() {
    playVoice(String(props.message.id), parsed.value.url, Number(parsed.value.duration) || undefined);
  }
</script>

<style scoped lang="scss">
  .message-item { margin-bottom: 10rpx; }
  .date-message, .system-message {
    width: fit-content; border-radius: 12rpx; padding: 8rpx 16rpx; margin-bottom: 16rpx;
    background-color: var(--ui-BG-3); color: #999; font-size: 24rpx;
  }
  .chat-avatar {
    width: 70rpx; height: 70rpx; border-radius: 50%; flex-shrink: 0;
    display: flex; align-items: center; justify-content: center; overflow: hidden;
    font-size: 28rpx;
  }
  .avatar-peer { background: #DCEBDF; color: #246A54; }
  .avatar-self { background: #246A54; color: #fff; }
  .avatar-img { width: 70rpx; height: 70rpx; border-radius: 50%; }
  .message-box {
    max-width: 50%; font-size: 16px; white-space: normal; word-break: break-all; word-wrap: break-word;
    padding: 20rpx; color: #fff; margin-top: 3px; margin-bottom: 9px;
    background: linear-gradient(90deg, #246A54, #3D8B6E);
    border-radius: 10px 0 10px 10px;
    &.self { background: linear-gradient(90deg, #246A54, #3D8B6E); }
    &:not(.self) { background: #fff; color: #333; border-radius: 0 10px 10px 10px; }
    &.muted { background: transparent; color: #9FAAB3; font-size: 13px; padding: 4px 8px; }
    :deep() { .imgred, img { width: 100%; } }
  }
  .voice-box {
    display: flex; align-items: center; gap: 8px; min-height: 42px; box-sizing: border-box;
    &.self { flex-direction: row-reverse; }
  }
  .voice-icon { display: flex; align-items: flex-end; gap: 3px; height: 16px; }
  .voice-bar { width: 3px; height: 8px; border-radius: 2px; background: #8FB39E; }
  .message-box.self .voice-bar { background: #BFE0C8; }
  .voice-playing .voice-bar { animation: voice-bar .9s ease-in-out infinite; }
  .voice-playing .voice-bar:nth-child(2) { animation-delay: .2s; }
  .voice-playing .voice-bar:nth-child(3) { animation-delay: .4s; }
  @keyframes voice-bar { 0%, 100% { height: 6px; } 50% { height: 16px; } }
  .voice-duration { font-size: 14px; font-variant-numeric: tabular-nums; }
  .message-img { width: 100px; height: 100px; border-radius: 6rpx; }
  .receipt-row { display: flex; justify-content: flex-end; padding-right: 94rpx; margin-top: -4px; }
  .receipt-text { font-size: 20rpx; color: #9FAAB3; }
</style>
