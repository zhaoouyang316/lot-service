<template>
  <su-popup :show="showTools" round="16" @close="handleClose">
    <view class="ss-modal-box ss-flex-col">
      <slot></slot>
      <view class="content ss-flex ss-flex-1">
        <template v-if="toolsMode === 'emoji'">
          <view class="emoji-panel">
            <s-guard-emoji-picker @select="onEmoji" />
          </view>
        </template>
        <!-- 工具：图片（IM IMAGE=102，本地上传）；商品/订单已裁掉 -->
        <template v-else>
          <view class="tool-item">
            <s-uploader
              file-mediatype="image"
              :imageStyles="{ width: 50, height: 50, border: false }"
              @select="imageSelect({ type: 'image', data: $event })"
            >
              <view class="tool-icon"><uni-icons type="image" :size="30" color="#507660" /></view>
            </s-uploader>
            <view>图片</view>
          </view>
          <!-- 2026-11-23 VOIP：微信硬件语音通话（E1 主入口，微信「+」打电话同款位置） -->
          <view class="tool-item" @tap="onVoipCall">
            <view class="tool-icon"><uni-icons type="phone-filled" :size="30" color="#507660" /></view>
            <view>语音通话</view>
          </view>
        </template>
      </view>
    </view>
  </su-popup>
</template>

<script setup>
  const props = defineProps({
    toolsMode: { type: String, default: '' },
    showTools: { type: Boolean, default: () => false },
  });
  const emits = defineEmits(['onEmoji', 'imageSelect', 'voipCall', 'close']);

  function handleClose() { emits('close'); }
  function onEmoji(emoji) { emits('onEmoji', emoji); }
  function imageSelect(val) { emits('imageSelect', val); }
  function onVoipCall() { emits('voipCall'); }
</script>

<style scoped lang="scss">
  .content {
    width: 100%; align-content: space-around; border-top: 1px solid #dfdfdf; padding: 20rpx 0 0;
    .emoji-panel { width: 100%; box-sizing: border-box; padding: 0 12px 10px; }
    .tool-item {
      width: 33.3%; height: 280rpx; text-align: center; font-size: 24rpx; color: #333;
      display: flex; flex-direction: column; align-items: center; justify-content: center;
      .tool-icon {
        width: 90rpx; height: 90rpx; border-radius: 20rpx; background: #F1F5EB;
        display: flex; align-items: center; justify-content: center; margin-bottom: 16rpx;
      }
    }
    :deep() {
      .uni-file-picker__container { justify-content: center; }
      .file-picker__box { display: none; &:last-of-type { display: flex; } }
    }
  }
</style>
