<template>
  <view class="poster-page">
    <text>{{ message }}</text>
    <canvas-poster v-if="shareInfo" ref="poster" :show="true" :share-info="shareInfo" @close="close" />
  </view>
</template>

<script setup>
  import { getCurrentInstance, nextTick, ref } from 'vue';
  import { onLoad, onUnload } from '@dcloudio/uni-app';
  import CanvasPoster from './components/canvas-poster/index.vue';

  const page = getCurrentInstance().proxy;
  const poster = ref();
  const shareInfo = ref(null);
  const message = ref('正在生成海报…');
  let channel;
  let unloaded = false;

  async function showPoster(info) {
    if (!info || unloaded) return;
    shareInfo.value = info;
    await nextTick();
    if (unloaded) return;
    try {
      await poster.value.getPoster();
    } catch {
      if (!unloaded) {
        shareInfo.value = null;
        message.value = '生成失败，请返回后重试';
      }
    }
  }

  function close() {
    uni.navigateBack({ fail: () => uni.reLaunch({ url: '/pages/guard/home/index' }) });
  }

  onLoad(() => {
    channel = page.getOpenerEventChannel();
    channel?.once('poster-data', showPoster);
    if (getCurrentPages().length === 1) message.value = '请从分享菜单打开海报';
  });
  onUnload(() => {
    unloaded = true;
    channel?.off('poster-data', showPoster);
  });
</script>

<style scoped>
  .poster-page { display: flex; justify-content: center; padding: 72rpx 32rpx; color: #526258; }
</style>
