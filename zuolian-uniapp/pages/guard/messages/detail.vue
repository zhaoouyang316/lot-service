<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}" title="消息详情">
    <view class="guard-page"><view class="gm-detail" v-if="event">
      <view class="gm-panel" :class="{'gm-event-urgent':kind==='sos'}"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="22px 20px">
        <view class="gm-event-top"><view class="gm-type"><view class="gm-event-icon" :class="{'gm-event-icon-urgent':kind==='sos'}"><uni-icons :type="kind==='sos'?'help':kind==='heart'?'notification':'chat'" :size="23" :color="kind==='sos'?'#A66635':'#507660'" /></view><text class="gm-type-label">{{event.category}}</text></view><uni-tag :text="event.status" :customStyle="kind==='sos'?'background:#FAF0E5;color:#9E6236;border:none;border-radius:7px;padding:4px 8px;font-size:12px;line-height:18px;':'background:#EFF4EE;color:#507660;border:none;border-radius:7px;padding:4px 8px;font-size:12px;line-height:18px;'" /></view>
        <text class="gm-event-title">{{title}}</text>
        <text class="gm-event-description">{{event.description}}</text>
      </uni-card></view>

      <view class="gm-section-heading"><text>事件信息</text></view>
      <view class="gm-panel gm-information"><uni-list :border="false">
        <uni-list-item title="关联设备" :rightText="event.deviceName" :clickable="true" :showArrow="true" @click="openDevice" />
        <uni-list-item title="守护对象" rightText="爸爸" />
        <uni-list-item title="发生时间" :rightText="'今天 '+event.time" />
      </uni-list></view>

      <view class="gm-section-heading"><text>{{kind==='sos'?'处理进度':'消息进度'}}</text></view>
      <view class="gm-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="22px 15px 16px"><uni-steps :options="steps" :active="0" direction="column" activeColor="#507660" /></uni-card></view>

      <view class="gm-action-panel">
        <button v-if="kind==='sos'" class="ss-reset-button gm-primary" @tap="notice('演示操作','事件处理接口暂未接入，本次不会确认求助或改变真实状态。')"><uni-icons type="personadd" :size="20" color="#FFFFFF" /><text class="gm-primary-label">确认接手</text></button>
        <button v-else class="ss-reset-button gm-primary" @tap="openDevice"><uni-icons type="list" :size="20" color="#FFFFFF" /><text class="gm-primary-label">查看关联设备</text></button>
        <text class="gm-action-description">{{kind==='sos'?'确认接手后，家人可了解谁在跟进。':'结合设备记录了解本次提醒。'}}</text>
      </view>
      <text class="gm-preview-note">此页为设计样例，不会处理真实求助或发送通知。</text>
    </view><view v-else class="g-empty">消息不存在或不可访问</view></view>
  </s-layout>
</template>
<script>
  import { goGuard, guardNotice } from '@/sheep/guard/demo';
  import { markDemoMessageRead } from '@/sheep/guard/messages';
  const events={
    sos:{title:'爸爸发起了求助',category:'紧急求助',status:'待确认',time:'09:36',deviceName:'求助胸卡',deviceId:'sample-sos',description:'爸爸按下了求助键，请及时了解情况并与家人联系。'},
    heart:{title:'爸爸的心率记录提醒',category:'设备提醒',status:'待跟进',time:'09:31',deviceName:'智能睡测仪',deviceId:'sample-bed',description:'设备上报的心率记录超出设定范围，可前往设备详情查看相关数据。'},
  };
  export default {
    data(){return {kind:'sos'};},
    onLoad(q){this.kind=q.id||'sos';if(events[this.kind])markDemoMessageRead(this.kind);},
    computed:{
      event(){return events[this.kind]||null;},
      title(){return this.event?.title||'消息不存在';},
      steps(){return this.event?[{title:this.kind==='sos'?'设备发起求助':'设备产生提醒',desc:'今天 '+this.event.time},{title:this.kind==='sos'?'等待家人接手':'等待跟进',desc:this.kind==='sos'?'尚无家人确认接手':'可查看关联设备，了解具体记录'}]:[];},
    },
    methods:{notice:guardNotice,openDevice(){if(this.event)goGuard('device/detail',{id:this.event.deviceId});}},
  };
</script>
<style lang="scss">
  @import "@/sheep/guard/styles/page.scss";
  .gm-detail{padding:16px 16px calc(30px + env(safe-area-inset-bottom));}
  .gm-panel{background:#FFFFFF;border:1rpx solid #E3E9E0;border-radius:20px;overflow:hidden;box-shadow:0 3px 14px rgba(35,59,50,.02);}
  .gm-event-urgent{border-color:#E8D4BD;}
  .gm-event-top{display:flex;align-items:center;justify-content:space-between;}
  .gm-type{display:flex;align-items:center;}
  .gm-event-icon{display:flex;align-items:center;justify-content:center;width:40px;height:40px;background:#EFF4EE;border-radius:13px;}
  .gm-event-icon-urgent{background:#FAF0E5;}
  .gm-type-label{margin-left:10px;color:#7A8980;font-size:13px;line-height:22px;}
  .gm-event-title{display:block;font-size:23px;font-weight:600;line-height:34px;color:#233B32;margin-top:20px;}
  .gm-event-description{display:block;font-size:14px;line-height:25px;color:#7A8980;margin-top:9px;}
  .gm-section-heading{padding:24px 3px 12px;font-size:14px;line-height:22px;font-weight:600;color:#536B5B;}
  .gm-information{padding:4px 6px;}
  .gm-action-panel{margin-top:24px;}
  .gm-primary{display:flex;align-items:center;justify-content:center;width:100%;min-height:52px;padding:14px 18px;border-radius:14px;line-height:24px;background:#246A54;color:#FFFFFF;}
  .gm-primary-label{font-size:16px;line-height:24px;font-weight:500;margin-left:9px;white-space:nowrap;}
  .gm-action-description{display:block;color:#7A8980;font-size:12px;line-height:21px;text-align:center;margin-top:10px;}
  .gm-preview-note{display:block;color:#98A198;font-size:11px;line-height:20px;text-align:center;margin-top:22px;}
</style>
