<template>
  <view class="send-wrap" :class="{ 'send-wrap-voice': voiceMode }">
    <button v-if="allowVoice" class="ss-reset-button input-tool" hover-class="input-tool-pressed"
      :aria-label="voiceMode ? '切换到文字输入' : '切换到语音输入'" @tap.stop="toggleVoiceMode">
      <uni-icons :type="voiceMode ? 'compose' : 'mic'" :size="23" color="#246A54" />
    </button>
    <view v-if="voiceMode" class="voice-hold" :class="{ recording }" aria-label="按住说话"
      @touchstart.stop.prevent="onVoiceStart" @touchend.stop.prevent="onVoiceEnd" @touchcancel.stop="onVoiceCancel">
      <uni-icons type="mic" :size="22" :color="recording ? '#FFFFFF' : '#246A54'" />
      <text>{{ recording ? '松开发送' : '按住说话' }}</text>
    </view>
    <template v-else>
      <view class="text-entry">
        <optimize-input :input-border="false" :clearable="false" v-model="message" placeholder="发家书…" />
      </view>
      <button class="ss-reset-button input-tool" :class="{ 'input-tool-selected': toolsMode === 'emoji' }"
        hover-class="input-tool-pressed" aria-label="表情" @tap.stop="onTools('emoji')">
        <text class="sicon-basic emoji-trigger" aria-hidden="true"></text>
      </button>
      <button v-if="message.trim()" class="ss-reset-button send-btn" :disabled="isDisabled || sending" @tap="sendMessage">
        {{ sending ? '发送中' : '发送' }}
      </button>
      <button v-else class="ss-reset-button input-tool" :class="{ 'input-tool-selected': toolsMode === 'tools' }"
        hover-class="input-tool-pressed" aria-label="图片工具" @tap.stop="onTools('tools')">
        <uni-icons type="plusempty" :size="24" color="#246A54" />
      </button>
    </template>
  </view>
</template>

<script setup>
  // 语音家书 · 输入栏（复制 pages/chat/messageInput 改造：新增麦克风切换「按住说话」，
  // 录音事件抛给页面处理；表情/工具/发送保留）。原 pages/chat 不动。
  import { computed, ref } from 'vue';
  import OptimizeInput from './optimize-input.vue';

  const props = defineProps({
    allowVoice: { type: Boolean, default: true },
    modelValue: { type: String, default: '' },
    toolsMode: { type: String, default: '' },
    recording: { type: Boolean, default: false },
    sending: { type: Boolean, default: false },
    isDisabled: { type: Boolean, default: false },
  });
  const emits = defineEmits(['update:modelValue', 'onTools', 'sendMessage', 'voiceStart', 'voiceEnd', 'voiceCancel']);

  const voiceMode = ref(false);
  const message = computed({
    get() { return props.modelValue; },
    set(v) { emits('update:modelValue', v); },
  });

  function toggleVoiceMode() {
    if (props.recording) return;
    voiceMode.value = !voiceMode.value;
  }
  function onTools(mode) { emits('onTools', mode); }
  function sendMessage() { emits('sendMessage'); }
  function onVoiceStart() { emits('voiceStart'); }
  function onVoiceEnd() { emits('voiceEnd'); }
  function onVoiceCancel() { emits('voiceCancel'); }
</script>

<style scoped lang="scss">
  .send-wrap { display: flex; align-items: center; gap: 6px; padding: 8px 12px; border-top: 1rpx solid #E3E9E0; background: #FFFFFF; }
  .send-wrap-voice { gap: 10px; padding: 10px 12px; }
  .send-wrap .input-tool { display: flex; flex: 0 0 44px; align-items: center; justify-content: center; width: 44px; height: 44px; border-radius: 12px; background: #F0F5EF; }
  .send-wrap .input-tool-selected, .send-wrap .input-tool-pressed { background: #DDEBDE; }
  .emoji-trigger { color: #246A54; font-size: 25px; line-height: 1; }
  .text-entry { flex: 1; min-width: 0; min-height: 44px; border-radius: 12px; background: #F3F6F2; }
  .voice-hold { display: flex; flex: 1; min-width: 0; min-height: 56px; align-items: center; justify-content: center; gap: 8px; border: 1rpx solid #C8DDCE; border-radius: 14px; background: #E8F1E9; color: #246A54; font-size: 17px; font-weight: 600; }
  .voice-hold.recording { background: #246A54; border-color: #246A54; color: #FFFFFF; }
  .send-wrap .send-btn { flex-shrink: 0; min-width: 52px; height: 44px; padding: 0 8px; border-radius: 12px; background: #246A54; color: #FFFFFF; font-size: 14px; }
  .send-wrap .send-btn[disabled] { opacity: .55; }
</style>
