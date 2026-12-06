<!-- Guard-only quick navigation; reuse the project's popup and modal state. -->
<template>
  <su-popup :show="show" type="top" :round="20" backgroundColor="#F6F7F3" @close="closeMenuTools">
    <su-status-bar />
    <view class="guard-menu">
      <view class="guard-menu-heading">
        <text class="guard-menu-title">快捷菜单</text>
        <button class="ss-reset-button guard-menu-close" aria-label="关闭快捷菜单" @tap="closeMenuTools">
          <uni-icons type="closeempty" :size="24" color="#6D7D74" />
        </button>
      </view>
      <view class="guard-menu-items">
        <button v-for="item in items" :key="item.path" class="ss-reset-button guard-menu-item" @tap="navigate(item.path)">
          <view class="guard-menu-icon"><uni-icons :type="item.icon" :size="28" color="#246A54" /></view>
          <text class="guard-menu-label">{{ item.title }}</text>
        </button>
      </view>
    </view>
  </su-popup>
</template>

<script setup>
  import { computed } from 'vue';
  import sheep from '@/sheep';
  import { closeMenuTools } from '@/sheep/hooks/useModal';

  const show = computed(() => sheep.$store('modal').menu);
  const items = [
    { title: '首页', icon: 'home', path: '/pages/guard/home/index' },
    { title: '设备', icon: 'list', path: '/pages/guard/device/list' },
    { title: '消息', icon: 'chat', path: '/pages/guard/messages/index' },
    { title: '我的', icon: 'person', path: '/pages/guard/profile/index' },
  ];

  function navigate(url) {
    closeMenuTools();
    const pages = getCurrentPages();
    if (pages[pages.length - 1]?.route === url.slice(1)) return;
    // These are ordinary pages, not native tabBar routes. Reset the page stack.
    uni.reLaunch({ url });
  }
</script>

<style lang="scss" scoped>
  .guard-menu { padding: 20rpx 32rpx 40rpx; color: #233B32; }
  .guard-menu-heading { display: flex; align-items: center; justify-content: space-between; }
  .guard-menu-title { font-size: 36rpx; font-weight: 600; }
  .guard-menu-close { width: 88rpx; height: 88rpx; display: flex; align-items: center; justify-content: center; }
  .guard-menu-items { display: flex; padding-top: 20rpx; }
  .guard-menu-item { flex: 1; display: flex; flex-direction: column; align-items: center; padding: 16rpx 0; }
  .guard-menu-icon { width: 104rpx; height: 104rpx; border-radius: 28rpx; background: #E8F1E9; display: flex; align-items: center; justify-content: center; }
  .guard-menu-label { margin-top: 18rpx; font-size: 28rpx; color: #233B32; }
</style>

