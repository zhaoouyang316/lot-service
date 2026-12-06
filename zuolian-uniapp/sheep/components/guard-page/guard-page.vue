<template>
 <s-layout :onShareAppMessage="false" :title="title" navbar="normal" color="#293848" navbarBackgroundColor="#F5F6F8" :bgStyle="{ color: '#F5F6F8' }">
 <view class="guard-page">
  <view class="g-content"><slot /></view>
  <su-tabbar v-if="tab" :value="tab" activeColor="#A36939" inactiveColor="#697B89" :fixed="true" :placeholder="true" :safeAreaInsetBottom="true" :customStyle="{ background: '#FFFFFF' }">
    <su-tabbar-item v-for="item in tabs" :key="item.label" :name="item.label" :text="item.label" @click="openTab(item)">
      <template #active-icon><uni-icons :type="item.uniIcon" color="#A36939" :size="24" /></template>
      <template #inactive-icon><uni-icons :type="item.uniIcon" color="#697B89" :size="24" /></template>
    </su-tabbar-item>
  </su-tabbar>
 </view>
</s-layout>
</template>
<script>
export default {
 props:{title:{type:String,default:''},back:{type:Boolean,default:true},tab:{type:String,default:''}},
 data(){return {statusHeight:0,tabs:[{label:'首页',icon:'home',uniIcon:'home',path:'home/index'},{label:'设备',icon:'device',uniIcon:'list',path:'device/list'},{label:'消息',icon:'message',uniIcon:'chat',path:'messages/index'},{label:'我的',icon:'person',uniIcon:'person',path:'profile/index'}]};},
 mounted(){try{const info=typeof uni.getWindowInfo==='function'?uni.getWindowInfo():uni.getSystemInfoSync();this.statusHeight=info.statusBarHeight||0;}catch(error){}},
 methods:{goBack(){if(getCurrentPages().length>1)uni.navigateBack();else uni.reLaunch({url:'/pages/guard/home/index'});},openTab(item){uni.reLaunch({url:'/pages/guard/'+item.path});}}
};
</script>
<style lang="scss">
@import "@/sheep/guard/styles/page.scss";
</style>