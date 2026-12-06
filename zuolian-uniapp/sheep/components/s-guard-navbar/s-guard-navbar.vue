<!-- Shared header for Guard subpages; keep the framework navbar/status bar. -->
<template>
  <su-navbar :title="title" :height="navHeight" :leftWidth="showBack?(showMenu?104:52):(showMenu?52:0)" :statusBar="true" :placeholder="true" :fixed="true" :backgroundColor="backgroundColor" color="#233B32" :border="false">
    <template #left>
      <view class="guard-nav-controls">
        <button v-if="showBack" class="ss-reset-button guard-nav-control" aria-label="返回" hover-class="guard-nav-control-pressed" @tap="back">
          <view class="guard-nav-control-surface"><image class="guard-nav-control-back" src="/static/guard/icons/nav-control-back.png" mode="aspectFit" /></view>
        </button>
        <button v-if="showMenu" class="ss-reset-button guard-nav-control" aria-label="打开快捷菜单" hover-class="guard-nav-control-pressed" @tap="showMenuTools">
          <view class="guard-nav-control-surface guard-nav-control-menu"><image class="guard-nav-control-grid" src="/static/guard/icons/nav-control-menu.png" mode="aspectFit" /></view>
        </button>
      </view>
    </template>
    <template #center><text class="guard-subpage-title" :style="{maxWidth:titleWidth+'px'}">{{title}}</text></template>
  </su-navbar>
</template>
<script setup>
  import { ref, onMounted, onBeforeUnmount } from 'vue';
  import { showMenuTools } from '@/sheep/hooks/useModal';
  defineProps({title:{type:String,default:''},backgroundColor:{type:String,default:'#F6F7F3'},showMenu:{type:Boolean,default:true},showBack:{type:Boolean,default:true}});
  const emit=defineEmits(['metrics']);
  const navHeight=ref(48);
  const titleWidth=ref(160);
  function measure(){
    const info=typeof uni.getWindowInfo==='function'?uni.getWindowInfo():uni.getSystemInfoSync();
    let side=112;
    navHeight.value=48;
    // #ifdef MP-WEIXIN
    if(typeof uni.getMenuButtonBoundingClientRect==='function'){
      const capsule=uni.getMenuButtonBoundingClientRect();
      if(capsule?.height && capsule?.left){
        navHeight.value=Math.max(44,capsule.height+Math.max(0,capsule.top-(info.statusBarHeight||0))*2);
        side=Math.max(side,info.windowWidth-capsule.left+12);
      }
    }
    // #endif
    titleWidth.value=Math.max(72,info.windowWidth-side*2);
    emit('metrics',{height:navHeight.value+(info.statusBarHeight||0)});
  }
  function home(){uni.reLaunch({url:'/pages/guard/home/index'});}
  function back(){
    if(getCurrentPages().length>1){uni.navigateBack({delta:1,fail:home});}else{home();}
  }
  onMounted(()=>{measure();uni.onWindowResize?.(measure);});
  onBeforeUnmount(()=>{uni.offWindowResize?.(measure);});
</script>
<style lang="scss" scoped>
  .guard-nav-controls{display:flex;align-items:center;}
  .guard-nav-control{display:flex;align-items:center;justify-content:center;width:44px;height:44px;padding:0;flex-shrink:0;}
  .guard-nav-control-surface{display:flex;align-items:center;justify-content:center;width:36px;height:36px;border-radius:12px;background:#FFFFFF;border:1rpx solid #E0E7DB;box-sizing:border-box;}
  .guard-nav-control-menu{background:#EBF1E6;border-color:#EBF1E6;margin-left:3px;}
  .guard-nav-control-back{display:block;width:22px;height:22px;}
  .guard-nav-control-grid{display:block;width:20px;height:20px;}
  .guard-nav-control-pressed{opacity:.65;}
  .guard-subpage-title{display:block;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;color:#233B32;font-size:17px;font-weight:600;line-height:24px;}
</style>
