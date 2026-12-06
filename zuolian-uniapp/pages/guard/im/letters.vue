<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}" title="语音家书">
    <view class="guard-page">
      <view class="g-content">
        <view v-if="!loggedIn" class="g-empty">
          <text>登录后查看家书</text>
          <button class="ss-reset-button g-secondary" @tap="login">登录</button>
        </view>
        <view v-else-if="error" class="g-empty">
          <text>{{ error }}</text>
          <button class="ss-reset-button g-secondary" @tap="load">重试</button>
        </view>
        <view v-else-if="!guards.length" class="g-empty">
          <text>{{ loading ? '正在加载…' : '暂无家书会话' }}</text>
        </view>
        <s-guard-message-card v-for="guard in guards" :key="guard.id" :message="guard"
          :unread="guard.unreadCount > 0" @select="openChat" />
      </view>
    </view>
  </s-layout>
</template>

<script setup>
  import { computed, ref, watch } from 'vue';
  import { onShow } from '@dcloudio/uni-app';
  import { showAuthModal } from '@/sheep/hooks/useModal';
  import ImApi from '@/sheep/api/im';
  import $store from '@/sheep/store';
  import { toFamilyConversationCard } from '@/sheep/guard/im-conversation';
  import { goGuard } from '@/sheep/guard/demo';

  const guards = ref([]);
  const loading = ref(false);
  const error = ref('');
  const userStore = $store('user');
  const loggedIn = computed(() => userStore.isLogin);
  let loadVersion = 0;

  async function load() {
    const version = ++loadVersion;
    error.value = '';
    if (!loggedIn.value) {
      guards.value = [];
      loading.value = false;
      return;
    }
    loading.value = true;
    try {
      const list = await ImApi.conversations();
      if (version !== loadVersion || !loggedIn.value) return;
      guards.value = (list || []).filter(conversation => conversation.device).map(toFamilyConversationCard);
    } catch (cause) {
      if (version !== loadVersion || !loggedIn.value) return;
      error.value = cause?.message || '家书加载失败';
      guards.value = [];
    } finally {
      if (version === loadVersion) loading.value = false;
    }
  }

  function openChat(guard) {
    goGuard('im/frame/index', { peerId: guard.peerId, peerName: guard.title });
  }

  function login() {
    showAuthModal('guardQuickLogin');
  }

  onShow(load);
  watch(loggedIn, load);
</script>

<style lang="scss">
  @import "@/sheep/guard/styles/page.scss";
</style>
