<template>
  <s-layout :guardShowBack="false" :guardShowMenu="false" menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}" title="我的">
    <view class="guard-page">
      <view class="gp-content gp-root-content">
        <view class="gp-account-hero"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="0">
          <template #cover>
            <view class="gp-account-surface" @tap="openAccount">
              <view class="gp-hero-orbit gp-hero-orbit-one" aria-hidden="true" /><view class="gp-hero-orbit gp-hero-orbit-two" aria-hidden="true" />
              <view class="gp-account gp-account-foreground">
                <view class="gp-hero-avatar"><uni-icons type="person" :size="32" color="#426C54" /></view>
                <view class="gp-account-copy"><text class="gp-hero-eyebrow">我的账号</text><text class="gp-hero-name">{{accountName}}</text><text class="gp-hero-caption">{{loggedIn?'已登录 · 家属端':'登录后查看已授权设备'}}</text></view>
              </view>
            </view>
          </template>
        </uni-card></view>
        <view v-if="loggedIn && identityError" class="gp-panel gp-login-identity"><text class="gp-login-error">{{identityError}}</text><button class="ss-reset-button gp-login-refresh" @tap="loadIdentity">重新读取账号信息</button></view>
        <view class="gp-section-heading"><text>我的守护</text></view>
        <view class="gp-panel"><uni-list :border="false">
          <uni-list-item v-for="item in items.slice(0,4)" :key="item.kind" :showArrow="true" :clickable="true" @click="item.route?go(item.route):go('profile/section',{kind:item.kind})">
            <template #header><view class="gp-menu-icon"><uni-icons :type="item.icon" :size="21" color="#507660" /></view></template>
            <template #body><view class="gp-menu-copy"><text class="gp-menu-title">{{item.title}}</text><text class="gp-menu-description">{{item.description}}</text></view></template>
          </uni-list-item>
        </uni-list></view>
        <view class="gp-section-heading"><text>服务与设置</text></view>
        <view class="gp-panel"><uni-list :border="false">
          <uni-list-item v-for="item in items.slice(4)" :key="item.kind" :showArrow="true" :clickable="true" @click="go('profile/section',{kind:item.kind})">
            <template #header><view class="gp-menu-icon"><uni-icons :type="item.icon" :size="21" color="#507660" /></view></template>
            <template #body><view class="gp-menu-copy"><text class="gp-menu-title">{{item.title}}</text><text class="gp-menu-description">{{item.description}}</text></view></template>
          </uni-list-item>
          <uni-list-item :showArrow="true" :clickable="true" @click="openAccount">
            <template #header><view class="gp-menu-icon"><uni-icons type="person" :size="21" color="#507660" /></view></template>
            <template #body><view class="gp-menu-copy"><text class="gp-menu-title">账号与登录</text><text class="gp-menu-description">{{loggedIn?'刷新账号信息或退出登录':'手机号快捷登录'}}</text></view></template>
          </uni-list-item>
        </uni-list></view>
      </view>
<s-guard-tabbar active="我的" />
    </view>
  </s-layout>
</template>
<script>
  import {showAuthModal} from '@/sheep/hooks/useModal';
  import $store from '@/sheep/store';
  import AuthApi from '@/sheep/api/member/auth';
  import { goGuard, guardNotice } from '@/sheep/guard/demo';
  export default {
    data() { return {userStore:$store('user'),identityError:'',identityLoading:false, items: [
      {kind:'family',title:'守护对象与家人',description:'查看家人与绑定设备',icon:'staff',route:'family/index'},
      {kind:'letters',title:'语音家书',description:'看家人的语音与文字消息',icon:'chat',route:'im/letters'},
      {kind:'voipRecords',title:'通话记录',description:'微信语音通话与未接来电',icon:'phone',route:'voip/records'},
      {kind:'lettersSettings',title:'家书设置',description:'通知与消息保留设置',icon:'sound',route:'im/settings'},
      {kind:'plans',title:'订阅与服务',description:'查看套餐、当前订阅与权益',icon:'gift',route:'service/plan'},
      {kind:'privacy',title:'隐私与授权',description:'知情确认与分享范围管理',icon:'locked',route:'consent/index'},
      {kind:'aftercare',title:'售后与服务',description:'工单、退款与回收进度',icon:'phone',route:'service/aftercare'},
      {kind:'help',title:'帮助与客服',description:'常见问题、热线与工单',icon:'headphones',route:'service/help'},
      {kind:'dataExport',title:'数据与注销',description:'导出我的数据、注销与身故申报',icon:'notification',route:'privacy/data'},
    ] }; },
    computed:{
      loggedIn(){return this.userStore.isLogin;},
      accountName(){return this.loggedIn?(this.userStore.userInfo?.nickname||'已登录用户'):'点击登录';},
      memberId(){const id=this.userStore.userInfo?.id;return this.loggedIn&&id!==undefined&&id!==null?String(id):'';},
    },
    watch:{loggedIn(value){if(value)this.loadIdentity();else this.identityError='';}},
    onShow(){if(this.loggedIn)this.loadIdentity();},
    methods: {
      async loadIdentity(){
        if(this.identityLoading||!this.loggedIn)return;
        this.identityLoading=true;this.identityError='';
        try{await this.userStore.getInfo();if(!this.memberId)this.identityError='账号信息暂未读取完整，请重试。';}
        catch(error){this.identityError='账号信息读取失败，请检查网络后重试。';}
        finally{this.identityLoading=false;}
      },
      openAccount(){
        if(!this.loggedIn){showAuthModal('guardQuickLogin');return;}
        uni.showActionSheet({itemList:['刷新账号信息','退出登录'],success:result=>{
          if(result.tapIndex===0){this.loadIdentity();return;}
          uni.showModal({title:'退出登录',content:'确定退出当前账号吗？',success:async result=>{
            if(!result.confirm)return;
            try{await AuthApi.logout();await this.userStore.logout();this.identityError='';}
            catch(error){uni.showToast({title:'退出失败，请稍后重试',icon:'none'});}
          }});
        }});
      },
      openRoot(path) { uni.reLaunch({url:'/pages/guard/'+path}); }, go: goGuard, notice: guardNotice },
  };
</script>
<style lang="scss">
  @import "@/sheep/guard/styles/page.scss";
  @import "@/sheep/guard/styles/profile.scss";
.gp-login-identity{margin-top:14px;}.gp-login-error{display:block;padding:10px 16px;color:#8C704D;font-size:12px;}.gp-login-refresh{padding:12px;color:#246A54;font-size:14px;}
</style>
