<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}" title="留言">
    <view class="guard-page"><view class="g-content im-content">
      <view v-if="guestMode" class="g-empty">
        <text>绑定设备后，可在这里给守护对象留言</text>
        <button class="ss-reset-button g-primary" @tap="showAuthModal">去登录</button>
      </view>
      <view v-else-if="loading" class="g-empty">正在读取留言对象…</view>
      <view v-else-if="error" class="g-empty"><text>{{error}}</text><button class="ss-reset-button g-secondary" @tap="load">重新加载</button></view>
      <template v-else>
        <view class="g-card im-friend" v-for="f in friends" :key="f.userId" @tap="openChat(f)">
          <view class="g-row">
            <view class="g-avatar" :class="{'im-avatar-device': f.device}">
              <image v-if="f.avatar" class="im-avatar-img" :src="f.avatar" mode="aspectFill" />
              <text v-else>{{ initial(f) }}</text>
            </view>
            <view class="g-grow">
              <view class="im-friend-name"><text class="im-friend-nick">{{ f.displayName || f.nickname }}</text><text v-if="f.device" class="g-badge">设备</text></view>
              <text class="g-small">{{ f.device ? '文字与语音留言，设备端可收听' : '文字与语音留言' }}</text>
            </view>
            <uni-icons type="right" :size="16" color="#9FAAB3" />
          </view>
        </view>
        <view v-if="!friends.length" class="g-empty">还没有留言对象<br/>绑定中控设备后会自动出现</view>
      </template>
    </view></view>
  </s-layout>
</template>

<script>
  // Guard IM conversation list (14 design): rows come from /im/friend/list; the device
  // flag marks device shadow members (mobile hub-* prefix) created on device binding.
  import { goGuard } from '@/sheep/guard/demo';
  import $store from '@/sheep/store';
  import { showAuthModal } from '@/sheep/hooks/useModal';
  import ImApi from '@/sheep/api/im';
  export default {
    data(){return {friends:[],loading:false,error:''};},
    computed:{ guestMode(){ return !$store('user').isLogin; } },
    onShow(){ if(!this.guestMode) this.load(); },
    methods:{
      showAuthModal,
      async load(){
        if(this.loading)return;
        this.loading=true;this.error='';this.friends=[];
        try{ this.friends=await ImApi.friendList()||[]; }
        catch(error){ this.error=error?.message||'留言对象读取失败'; }
        finally{ this.loading=false; }
      },
      initial(f){ return (f.displayName||f.nickname||'守').trim().charAt(0); },
      openChat(f){ goGuard('im/frame/index',{peerId:f.userId,peerName:f.displayName||f.nickname||''}); },
    },
  };
</script>

<style lang="scss">
  @import "@/sheep/guard/styles/page.scss";
  .im-content{padding-bottom:calc(32px + env(safe-area-inset-bottom));}
  .im-friend:active{background:#FAFCF9;}
  .im-avatar-device{background:#DCEBDF;}
  .im-avatar-img{width:56px;height:56px;border-radius:50%;display:block;}
  .im-friend-name{display:flex;align-items:center;gap:8px;min-width:0;}
  .im-friend-nick{font-size:16px;font-weight:500;color:#233B32;overflow:hidden;white-space:nowrap;text-overflow:ellipsis;}
</style>
