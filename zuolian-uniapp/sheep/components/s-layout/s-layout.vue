<template>
  <view
    class="page-app"
    :style="menuScope === 'guard' ? {'--guard-header-height': guardHeaderHeight + 'px', '--ui-BG-Main':'#246A54', '--ui-BG-Main-gradient':'#3E8065'} : {}"
    :class="['theme-' + sys?.mode, 'main-' + sys?.theme, 'font-' + sys?.fontSize]"
  >
    <view class="page-main" :style="[bgMain]">
      <!-- 顶部导航栏-情况1：默认通用顶部导航栏 -->
      <s-guard-navbar v-if="navbar === 'normal' && menuScope === 'guard'" :title="title" :showMenu="guardShowMenu" :showBack="guardShowBack" :backgroundColor="navbarBackgroundColor || '#F6F7F3'" @metrics="guardHeaderHeight = $event.height" />
      <su-navbar
        v-else-if="navbar === 'normal'"
        :title="title"
        statusBar
        :color="color"
        :tools="tools"
        :opacityBgUi="opacityBgUi"
        :backgroundColor="navbarBackgroundColor"
        @search="(e) => emits('search', e)"
        :defaultSearch="defaultSearch"
        :homeUrl="menuScope === 'guard' ? '/pages/guard/home/index' : '/pages/index/index'"
      />

      <!-- 顶部导航栏-情况2：装修组件导航栏-标准 -->
      <s-custom-navbar
        v-else-if="navbar === 'custom' && navbarMode === 'normal'"
        :data="navbarStyle"
        :showLeftButton="showLeftButton"
      />
      <view class="page-body" :style="[bgBody]">
        <!-- 顶部导航栏-情况3：沉浸式头部 -->
        <su-inner-navbar v-if="navbar === 'inner'" :title="title" />
        <view
          v-if="navbar === 'inner'"
          :style="[{ paddingTop: sheep?.$platform?.navbar + 'px' }]"
        ></view>

        <!-- 顶部导航栏-情况4：装修组件导航栏-沉浸式 -->
        <s-custom-navbar
          v-if="navbar === 'custom' && navbarMode === 'inner'"
          :data="navbarStyle"
          :showLeftButton="showLeftButton"
        />

        <!-- 页面内容插槽 -->
        <slot />

        <!-- 底部导航 -->
        <s-tabbar v-if="tabbar !== ''" :path="tabbar" />
      </view>
    </view>

    <view class="page-modal">
      <!-- 全局授权弹窗 -->
      <s-auth-modal />
      <!-- 全局分享弹窗：mall 装修页使用；guard 页面不挂（onShareAppMessage 关闭且图在演示 CDN，挂载即 404） -->
      <s-share-modal v-if="menuScope !== 'guard'" :shareInfo="shareInfo" />
      <!-- 全局快捷入口 -->
      <s-guard-menu-tools v-if="menuScope === 'guard'" />
      <s-menu-tools v-else />
    </view>
  </view>
</template>

<script setup>
  /**
   * 模板组件 - 提供页面公共组件，属性，方法
   */
  import { computed, onMounted, ref } from 'vue';
  import sheep from '@/sheep';
  import { isEmpty } from '@/sheep/helper/lodash';
  // #ifdef MP-WEIXIN
  import { onShareAppMessage, onShareTimeline } from '@dcloudio/uni-app';
  // #endif

  const props = defineProps({
    // Opt-in keeps the original mall quick menu unchanged.
    menuScope: { type: String, default: 'mall' },
    guardShowMenu: { type: Boolean, default: true },
    guardShowBack: { type: Boolean, default: true },
    title: {
      type: String,
      default: '',
    },
    navbar: {
      type: String,
      default: 'normal',
    },
    opacityBgUi: {
      type: String,
      default: 'bg-white',
    },
    // 顶部导航栏背景颜色（仅在 navbar === 'normal' 时生效）
    navbarBackgroundColor: {
      type: String,
      default: '',
    },
    color: {
      type: String,
      default: '',
    },
    tools: {
      type: String,
      default: 'title',
    },
    keyword: {
      type: String,
      default: '',
    },
    navbarStyle: {
      type: Object,
      default: () => ({
        styleType: '',
        type: '',
        color: '',
        src: '',
        list: [],
        showType: 'scroll',
        alwaysShow: 0,
      }),
    },
    bgStyle: {
      type: Object,
      default: () => ({
        src: '',
        color: 'var(--ui-BG-1)',
      }),
    },
    tabbar: {
      type: [String, Boolean],
      default: '',
    },
    onShareAppMessage: {
      type: [Boolean, Object],
      default: true,
    },
    leftWidth: {
      type: [Number, String],
      default: 100,
    },
    rightWidth: {
      type: [Number, String],
      default: 100,
    },
    defaultSearch: {
      type: String,
      default: '',
    },
    //展示返回按钮
    showLeftButton: {
      type: Boolean,
      default: false,
    },
  });
  const emits = defineEmits(['search']);

  const guardHeaderHeight = ref(48 + (sheep.$platform.device.statusBarHeight || 0));
  const sysStore = sheep.$store('sys');
  const userStore = sheep.$store('user');
  const appStore = sheep.$store('app');
  const modalStore = sheep.$store('modal');
  const sys = computed(() => sysStore);

  // 导航栏模式(因为有自定义导航栏 需要计算)
  const navbarMode = computed(() => {
    if (props.navbar === 'normal' || props.navbarStyle.styleType === 'normal') {
      return 'normal';
    }
    return 'inner';
  });

  // 背景1
  const bgMain = computed(() => {
    if (navbarMode.value === 'inner') {
      return {
        background: `${props.bgStyle.backgroundColor || props.bgStyle.color} url(${sheep.$url.cdn(
          props.bgStyle.backgroundImage,
        )}) no-repeat top center / 100% auto`,
      };
    }
    return {};
  });

  // 背景2
  const bgBody = computed(() => {
    if (navbarMode.value === 'normal') {
      return {
        background: `${props.bgStyle.backgroundColor || props.bgStyle.color} url(${sheep.$url.cdn(
          props.bgStyle.backgroundImage,
        )}) no-repeat top center / 100% auto`,
      };
    }
    return {};
  });

  // 分享信息
  const shareInfo = computed(() => {
    if (props.onShareAppMessage === true) {
      return sheep.$platform.share.getShareInfo();
    } else {
      if (!isEmpty(props.onShareAppMessage)) {
        sheep.$platform.share.updateShareInfo(props.onShareAppMessage);
        return props.onShareAppMessage;
      }
    }
    return {};
  });

  // #ifdef MP-WEIXIN
  // Honour the existing page opt-out. Share permission failure is non-blocking.
  if (props.onShareAppMessage !== false) {
    onMounted(() => {
      uni.showShareMenu({
        withShareTicket: true,
        menus: ['shareAppMessage', 'shareTimeline'],
        fail: (failure) => {
          console.warn('[微信分享] 分享菜单暂不可用：', failure?.errMsg || '平台拒绝');
        },
      });
    });
    onShareAppMessage(() => ({
      title: shareInfo.value.title || '',
      path: shareInfo.value.forward?.path || '',
      imageUrl: shareInfo.value.image || '',
    }));
    onShareTimeline(() => ({
      title: shareInfo.value.title || '',
      query: shareInfo.value.forward?.path || '',
      imageUrl: shareInfo.value.image || '',
    }));
  }
  // #endif

  // 组件中使用 onMounted 监听页面加载，不是页面组件不使用 onShow
  onMounted(() => {
    // #ifdef MP-ALIPAY
    uni.setNavigationBarTitle({
      title: '',
    });
    // #endif
    if (!isEmpty(shareInfo.value)) {
      sheep.$platform.share.updateShareInfo(shareInfo.value);
    }
  });
</script>

<style lang="scss" scoped>
  .page-app {
    position: relative;
    color: var(--ui-TC);
    background-color: var(--ui-BG-1) !important;
    z-index: 2;
    display: flex;
    width: 100%;
    height: 100vh;

    .page-main {
      position: absolute;
      z-index: 1;
      width: 100%;
      min-height: 100%;
      display: flex;
      flex-direction: column;

      .page-body {
        width: 100%;
        position: relative;
        z-index: 1;
        flex: 1;
      }

      .page-img {
        width: 100vw;
        height: 100vh;
        position: absolute;
        top: 0;
        left: 0;
        z-index: 0;
      }
    }
  }
</style>
