<!-- Shared navigation: 4 stable destinations, large targets and a clear active indicator. -->
<template>
  <su-tabbar :value="active" activeColor="#246A54" inactiveColor="#7A8980" :fixed="true" :placeholder="true" :safeAreaInsetBottom="true" :zIndex="50" :customStyle="{background:'#FFFFFF',borderTop:'1rpx solid #E5EAE2',paddingTop:'6px',paddingBottom:'6px',bottom:'0',boxShadow:'0 -4px 20px rgba(35,59,50,0.035)'}" :border="false">
    <su-tabbar-item v-for="item in items" :key="item.name" :name="item.name" :text="item.name" :badge="item.name==='消息'?unreadCount:0" :badgeStyle="{backgroundColor:'#BC6757',color:'#FFFFFF',top:'1px',right:'3px',fontSize:'10px'}" :customStyle="{height:'50px'}" @click="navigate(item)">
      <template #active-icon><view class="guard-nav-icon guard-nav-icon-active"><image class="guard-nav-image" :src="'/static/guard/icons/nav-'+item.icon+'-active.png'" mode="aspectFit" /></view></template>
      <template #inactive-icon><view class="guard-nav-icon"><image class="guard-nav-image" :src="'/static/guard/icons/nav-'+item.icon+'.png'" mode="aspectFit" /></view></template>
      <template #text><text class="guard-nav-label" :class="{'guard-nav-label-active':active===item.name}">{{item.name}}</text></template>
    </su-tabbar-item>
  </su-tabbar>
</template>
<script setup>
  import { computed } from 'vue';
  import { getDemoUnreadCount } from '@/sheep/guard/messages';
  const unreadCount=computed(()=>getDemoUnreadCount());
  const props=defineProps({active:{type:String,required:true}});
  const items=[{name:'首页',icon:'home',path:'home/index'},{name:'设备',icon:'devices',path:'device/list'},{name:'消息',icon:'messages',path:'messages/index'},{name:'我的',icon:'profile',path:'profile/index'}];
  function navigate(item){if(item.name!==props.active)uni.reLaunch({url:'/pages/guard/'+item.path});}
</script>
<style lang="scss" scoped>
  .guard-nav-icon{display:flex;align-items:center;justify-content:center;width:54px;height:28px;border-radius:16px;background:transparent;}
  .guard-nav-icon-active{background:#E5EFE3;}
  .guard-nav-image{display:block;width:24px;height:24px;}
  .guard-nav-label{display:block;margin-top:3px;font-size:12px;line-height:18px;color:#7A8980;font-weight:400;}
  .guard-nav-label-active{color:#246A54;font-weight:600;}
</style>
