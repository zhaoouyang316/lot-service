<script lang="ts" setup>
import { computed, h, ref } from 'vue';
import { useRoute, useRouter } from 'vue-router';

import { IconifyIcon as Icon } from '@vben/icons';
import { useUserStore } from '@vben/stores';

import { Badge, Input, message, Modal } from 'antdv-next';

import { requestClient } from '#/api/request';

import { useConversationStore } from '../store/conversationStore';
import { useFriendStore } from '../store/friendStore';
import { useImUiStore } from '../store/uiStore';
import { UserAvatar } from './user';

defineOptions({ name: 'ImToolBar' });

const route = useRoute();
const router = useRouter();
const userStore = useUserStore();
const conversationStore = useConversationStore();
const friendStore = useFriendStore();
const uiStore = useImUiStore();

/** 消息 Tab 的红点：所有非免打扰会话的未读总和 */
const totalUnread = computed(() => conversationStore.getTotalUnreadCount);
/** 通讯录 Tab 的红点：未处理好友申请数（接收方=我） */
const unhandledRequestCount = computed(
  () => friendStore.getUnhandledRequestCount,
);

const tabs = [
  { name: 'ImHomeConversation', icon: 'ep:chat-round' },
  { name: 'ImHomeContact', icon: 'mingcute:contacts-line' },
]; // 两个主 Tab；用路由 name 而非 path，避免前缀 / 嵌套调整后失效

// 当前路由是否命中 Tab：直接比对 route.name
const isActive = (name: string) => route.name === name;

// 切换 Tab：当前已选中时，消息 Tab 触发"滚动到下一个未读"（对齐微信 PC），其它 Tab 无动作
const goTab = (name: string) => {
  if (route.name === name) {
    if (name === 'ImHomeConversation') {
      uiStore.requestNextUnreadJump();
    }
    return;
  }
  router.push({ name });
};

// 跳转个人中心（路由 name=Profile）
const goProfile = () => router.push({ name: 'Profile' });

// Independent proof-of-concept entry; member and administrator identities never share login tokens.
function openH5Call() {
  const code = ref('');
  Modal.confirm({
    title: '接听小程序语音测试',
    content: () =>
      h('div', [
        h(
          'p',
          { style: 'margin-bottom:12px;color:#66756c' },
          '输入小程序通话页的通话码，然后在新页面开启麦克风。',
        ),
        h(Input, {
          placeholder: '32位通话码',
          maxlength: 32,
          'onUpdate:value': (value: string) => {
            code.value = value.trim();
          },
        }),
      ]),
    okText: '打开接听页面',
    cancelText: '取消',
    async onOk() {
      if (!/^[a-f0-9]{32}$/.test(code.value)) {
        message.warning('请输入完整的32位通话码');
        throw new Error('Invalid room code');
      }
      // Open synchronously inside user gesture, before the network call to avoid popup blocking.
      const popup = window.open('about:blank', '_blank');
      if (!popup) {
        message.warning('请允许浏览器打开通话窗口');
        throw new Error('Popup blocked');
      }
      popup.opener = null;
      try {
        const launch = await requestClient.post<{ launchUrl: string }>(
          '/im/rtc/h5-test/join',
          { roomCode: code.value },
        );
        if (
          !/^https:\/\/test\.veryxiang\.com\/guard-call\/index\.html#ticket=[a-f0-9]{32}$/.test(
            launch.launchUrl,
          )
        ) {
          throw new Error('通话页面地址配置不正确');
        }
        popup.location.replace(launch.launchUrl);
      } catch (error) {
        popup.close();
        throw error;
      }
    },
  });
}
</script>

<template>
  <!--
    ToolBar：IM 左侧工具栏
    布局：顶部头像 → 中间三 Tab（消息/好友/群聊）→ 底部设置
  -->
  <div
    class="flex flex-col items-center w-14 pt-4 pb-3 gap-2 flex-shrink-0 select-none bg-[#2b2b2b]"
  >
    <!-- 顶部用户头像，点击跳个人中心；走 UserAvatar 统一首字 / 哈希配色规则 -->
    <div class="mb-2 cursor-pointer" @click="goProfile">
      <UserAvatar
        :url="userStore.userInfo?.avatar"
        :name="userStore.userInfo?.nickname"
        :size="36"
        :clickable="false"
      />
    </div>

    <!-- 中间三 Tab -->
    <div class="flex flex-col items-center gap-2 flex-1 w-full">
      <div
        v-for="item in tabs"
        :key="item.name"
        class="flex items-center justify-center w-10 h-10 rounded-lg text-[#a0a0a0] cursor-pointer transition-all hover:text-white hover:bg-white/10"
        :class="{ 'bg-white/15 text-white': isActive(item.name) }"
        @click="goTab(item.name)"
      >
        <Badge
          v-if="item.name === 'ImHomeConversation' && totalUnread > 0"
          :count="totalUnread"
          :max="99"
          class="tool-bar__badge"
        >
          <Icon :icon="item.icon" class="tool-bar__icon" />
        </Badge>
        <Badge
          v-else-if="item.name === 'ImHomeContact' && unhandledRequestCount > 0"
          :count="unhandledRequestCount"
          :max="99"
          class="tool-bar__badge"
        >
          <Icon :icon="item.icon" class="tool-bar__icon" />
        </Badge>
        <Icon v-else :icon="item.icon" class="tool-bar__icon" />
      </div>
    </div>

    <!-- 底部设置按钮：点击跳个人中心 -->
    <div class="flex flex-col items-center gap-2 w-full">
      <button
        class="flex items-center justify-center w-10 h-10 rounded-lg text-[#a0a0a0] hover:text-white hover:bg-white/10"
        title="接听小程序语音测试"
        aria-label="接听小程序语音测试"
        @click="openH5Call"
      >
        <Icon icon="lucide:phone" class="tool-bar__icon" />
      </button>
      <div
        class="flex items-center justify-center w-10 h-10 rounded-lg text-[#a0a0a0] cursor-pointer transition-all hover:text-white hover:bg-white/10"
        @click="goProfile"
      >
        <Icon icon="ant-design:setting-outlined" class="tool-bar__icon" />
      </div>
    </div>
  </div>
</template>

<style scoped>
.tool-bar__icon {
  width: 22px;
  height: 22px;
}

/* 调整 AntD Badge 右上角红点位置 */
.tool-bar__badge :deep(.ant-badge-count) {
  top: 4px;
  right: 8px;
  border: none;
}
</style>
