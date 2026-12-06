<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}" title="求助详情">
    <view class="guard-page"><view class="g-content">
      <view class="demo-banner"><uni-icons type="info" :size="14" color="#8C704D" /><text>演示数据 · 不会提交真实业务</text></view>

      <view class="gev-detail" v-if="event && state">
        <view class="gev-panel" :class="{'gev-event-urgent':event.kind==='sos'}"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="22px 20px">
          <view class="gev-event-top">
            <view class="gev-type"><view class="gev-event-icon" :class="{'gev-event-icon-urgent':event.kind==='sos'}"><uni-icons :type="event.kind==='sos'?'help':'notification'" :size="23" :color="event.kind==='sos'?'#A66635':'#507660'" /></view><text class="gev-type-label">{{ event.category }} · {{ event.level }}</text></view>
            <uni-tag :text="eventStatusLabels[state.status]" :customStyle="statusTagStyle" />
          </view>
          <text class="gev-event-title">{{ event.title }}</text>
          <text class="gev-event-description">{{ event.description }}</text>
        </uni-card></view>

        <view class="gev-section-heading"><text>事件信息</text></view>
        <view class="gev-panel gev-information"><uni-list :border="false">
          <uni-list-item title="关联设备" :rightText="event.deviceName" :clickable="true" :showArrow="true" @click="openDevice" />
          <uni-list-item title="守护对象" rightText="爸爸" />
          <uni-list-item title="发生时间" :rightText="event.date + ' ' + event.time" />
        </uni-list></view>

        <view class="gev-section-heading"><text>通知进度</text><text class="gev-heading-note">已读不等于确认</text></view>
        <view class="gev-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="18px">
          <view class="gev-notify-row">
            <view class="gev-notify-stat"><text class="gev-notify-value">{{ notifiedCount }}</text><text class="gev-notify-label">已通知</text></view>
            <view class="gev-notify-stat"><text class="gev-notify-value">{{ readCount }}</text><text class="gev-notify-label">已读</text></view>
            <view class="gev-notify-stat"><text class="gev-notify-value">{{ state.ackBy ? 1 : 0 }}</text><text class="gev-notify-label">已接手</text></view>
          </view>
          <view class="gev-notify-members">
            <view v-for="n in state.notifications" :key="n.name" class="gev-notify-member">
              <view class="gev-notify-dot" :class="{'gev-notify-dot-read':n.read}" /><text>{{ n.name }} · {{ n.read ? '已读 ' + n.readAt : '未读' }}</text>
            </view>
          </view>
          <view v-if="event.escalateAfter && !state.ackBy" class="gev-escalate-note"><uni-icons type="notification" :size="13" color="#8C704D" /><text>无人接手 {{ event.escalateAfter }}后将自动升级，顺序呼叫下一位紧急联系人</text></view>
        </uni-card></view>

        <view class="gev-section-heading"><text>处理进度</text></view>
        <view class="gev-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="22px 15px 16px">
          <uni-steps :options="steps" :active="activeStep" direction="column" activeColor="#507660" />
          <view v-if="state.ackBy && state.status !== 'NOTIFIED'" class="gev-ack-note"><uni-icons type="person" :size="13" color="#507660" /><text>已由 {{ state.ackBy }} 接手（{{ state.ackAt }}），其他家人可协助但无需重复确认</text></view>
          <view v-if="state.result" class="gev-result-note"><text>处理结果：{{ state.result }}（{{ state.resolvedAt }}）</text></view>
          <view v-if="state.followUpNote" class="gev-result-note"><text>回访记录：{{ state.followUpNote }}（{{ state.followUpAt }}）</text></view>
        </uni-card></view>

        <view class="gev-action-panel">
          <template v-if="event.kind==='sos'">
            <button v-if="!state.ackBy" class="ss-reset-button gev-primary" @tap="ack"><uni-icons type="personadd" :size="20" color="#FFFFFF" /><text class="gev-primary-label">确认接手</text></button>
            <button v-if="!state.ackBy" class="ss-reset-button gev-secondary" @tap="simulatePeerAck"><text class="gev-secondary-label">演示：模拟张伟抢先接手</text></button>
            <button v-if="state.ackBy && state.status==='ACKNOWLEDGED'" class="ss-reset-button gev-primary" @tap="startProcessing"><text class="gev-primary-label">开始跟进处理</text></button>
            <button v-if="state.status==='ACKNOWLEDGED' || state.status==='PROCESSING'" class="ss-reset-button gev-secondary" @tap="resolveEvent"><text class="gev-secondary-label">标记已处理（需填结果）</text></button>
            <button v-if="state.status==='RESOLVED'" class="ss-reset-button gev-primary" @tap="followUpEvent"><text class="gev-primary-label">完成回访</text></button>
            <button class="ss-reset-button gev-secondary" @tap="contactFamily"><uni-icons type="phone" :size="17" color="#246A54" /><text class="gev-secondary-label">联系家人</text></button>
          </template>
          <template v-else>
            <button class="ss-reset-button gev-primary" @tap="openDevice"><uni-icons type="list" :size="20" color="#FFFFFF" /><text class="gev-primary-label">查看关联设备</text></button>
          </template>
          <text class="gev-action-description">{{ event.kind==='sos' ? '确认接手后，家人可了解谁在跟进；处理完成需填写结果。' : '结合设备记录了解本次提醒。' }}</text>
        </view>
        <text class="gev-preview-note">此页为演示原型：状态流转与真实通知不会提交，真实环境由后端事件状态机驱动。</text>
      </view><view v-else class="g-empty">消息不存在或不可访问</view>
    </view></view>
  </s-layout>
</template>
<script>
  import { goGuard, guardNotice } from '@/sheep/guard/demo';
  import { markDemoMessageRead } from '@/sheep/guard/messages';
  import { eventById, stateOf, eventStatusLabels, notifiedCount, readCount, flowStep, acknowledge, simulatePeerAck, startProcessing, resolve, followUp } from '@/sheep/guard/event';
  export default {
    data() { return { eventId: 'sos' }; },
    onLoad(query) {
      this.eventId = query?.id || 'sos';
      markDemoMessageRead(this.eventId);
    },
    computed: {
      event() { return eventById(this.eventId); },
      state() { return stateOf(this.eventId); },
      eventStatusLabels() { return eventStatusLabels; },
      notifiedCount() { return notifiedCount(this.eventId); },
      readCount() { return readCount(this.eventId); },
      statusTagStyle() {
        const style = 'border:none;border-radius:7px;padding:4px 8px;font-size:12px;line-height:18px;';
        const urgent = this.event?.kind === 'sos';
        if (this.state?.status === 'NOTIFIED') return style + (urgent ? 'background:#FAF0E5;color:#9E6236;' : 'background:#EFF4EE;color:#507660;');
        if (this.state?.status === 'RESOLVED' || this.state?.status === 'FOLLOW_UP') return style + 'background:#EFF4EE;color:#507660;';
        return style + 'background:#EAF1E8;color:#246A54;';
      },
      activeStep() { return flowStep(this.eventId); },
      steps() {
        const state = this.state;
        const event = this.event;
        if (!state || !event) return [];
        const steps = [
          { title: '设备发起' + (event.kind === 'sos' ? '求助' : '提醒'), desc: event.date + ' ' + event.time },
          { title: '通知家人', desc: '已通知 ' + notifiedCount(this.eventId) + ' 人 · 已读 ' + readCount(this.eventId) + ' 人' },
        ];
        if (event.kind === 'sos') {
          steps.push({ title: state.ackBy ? state.ackBy + ' 接手' : '等待家人接手', desc: state.ackBy ? state.ackAt : '无人接手将自动升级' });
          steps.push({ title: '处理完成', desc: state.result ? state.result : '需填写处理结果' });
          steps.push({ title: '回访', desc: state.followUpNote ? state.followUpNote : '确认老人状态平稳' });
        }
        return steps;
      },
    },
    methods: {
      go: goGuard,
      openDevice() { if (this.event) goGuard('device/detail', { id: this.event.deviceId }); },
      ack() {
        if (acknowledge(this.eventId, '我')) uni.showToast({ title: '演示：你已接手', icon: 'none' });
      },
      simulatePeerAck() {
        if (simulatePeerAck(this.eventId)) uni.showToast({ title: '演示：张伟已抢先接手', icon: 'none' });
      },
      startProcessing() { if (startProcessing(this.eventId)) uni.showToast({ title: '演示：已开始跟进', icon: 'none' }); },
      resolveEvent() {
        uni.showModal({
          title: '标记已处理', editable: true, placeholderText: '填写处理结果（必填）',
          success: ({ confirm, content }) => {
            const result = String(content || '').trim();
            if (!confirm) return;
            if (!result) { uni.showToast({ title: '请填写处理结果', icon: 'none' }); return; }
            if (resolve(this.eventId, result)) uni.showToast({ title: '演示：已标记处理', icon: 'none' });
          },
        });
      },
      followUpEvent() {
        uni.showModal({
          title: '完成回访', content: '确认已回访并了解老人当前状态？',
          success: ({ confirm }) => { if (confirm && followUp(this.eventId)) uni.showToast({ title: '演示：已完成回访', icon: 'none' }); },
        });
      },
      contactFamily() {
        uni.showActionSheet({
          itemList: ['拨打爸爸的电话（138****5678）', '给家人发家书说明情况'],
          success: ({ tapIndex }) => {
            if (tapIndex === 0) guardNotice('演示', '真实环境将发起电话呼叫；当前为原型，不拨打电话。');
            if (tapIndex === 1) goGuard('im/letters');
          },
        });
      },
    },
  };
</script>
<style lang="scss">
  @import "@/sheep/guard/styles/page.scss";
  .demo-banner{display:flex;align-items:center;gap:7px;background:#FAF3E7;border:1rpx solid #E8D9BC;border-radius:12px;padding:9px 13px;margin-bottom:12px;}
  .demo-banner text{color:#8C704D;font-size:12px;line-height:18px;}
  .gev-detail{padding-bottom:calc(30px + env(safe-area-inset-bottom));}
  .gev-panel{background:#FFFFFF;border:1rpx solid #E3E9E0;border-radius:20px;overflow:hidden;box-shadow:0 3px 14px rgba(35,59,50,.02);}
  .gev-event-urgent{border-color:#E8D4BD;}
  .gev-event-top{display:flex;align-items:center;justify-content:space-between;}
  .gev-type{display:flex;align-items:center;}
  .gev-event-icon{display:flex;align-items:center;justify-content:center;width:40px;height:40px;background:#EFF4EE;border-radius:13px;}
  .gev-event-icon-urgent{background:#FAF0E5;}
  .gev-type-label{margin-left:10px;color:#7A8980;font-size:13px;line-height:22px;}
  .gev-event-title{display:block;font-size:23px;font-weight:600;line-height:34px;color:#233B32;margin-top:20px;}
  .gev-event-description{display:block;font-size:14px;line-height:25px;color:#7A8980;margin-top:9px;}
  .gev-section-heading{display:flex;align-items:baseline;justify-content:space-between;padding:24px 3px 12px;font-size:14px;line-height:22px;font-weight:600;color:#536B5B;}
  .gev-heading-note{font-size:11px;color:#98A198;font-weight:400;}
  .gev-information{padding:4px 6px;}
  .gev-notify-row{display:flex;gap:10px;}
  .gev-notify-stat{flex:1;background:#F1F5EF;border-radius:12px;padding:12px 10px;text-align:center;}
  .gev-notify-value{display:block;font-size:21px;font-weight:600;color:#233B32;line-height:29px;}
  .gev-notify-label{display:block;font-size:12px;color:#6D7D74;margin-top:2px;}
  .gev-notify-members{margin-top:12px;}
  .gev-notify-member{display:flex;align-items:center;gap:7px;padding:5px 0;font-size:12px;color:#6D7D74;line-height:18px;}
  .gev-notify-dot{width:7px;height:7px;border-radius:50%;background:#C9D2C9;flex-shrink:0;}
  .gev-notify-dot-read{background:#246A54;}
  .gev-escalate-note{display:flex;align-items:center;gap:7px;margin-top:10px;background:#FAF3E7;border-radius:10px;padding:9px 11px;}
  .gev-escalate-note text{color:#8C704D;font-size:11px;line-height:17px;}
  .gev-ack-note{display:flex;align-items:center;gap:7px;margin-top:12px;background:#F1F5EF;border-radius:10px;padding:9px 11px;}
  .gev-ack-note text{color:#536B5B;font-size:12px;line-height:18px;}
  .gev-result-note{margin-top:10px;background:#F4F8F3;border-radius:10px;padding:9px 11px;}
  .gev-result-note text{color:#3F725D;font-size:12px;line-height:18px;}
  .gev-action-panel{margin-top:24px;}
  .gev-primary{display:flex;align-items:center;justify-content:center;width:100%;min-height:52px;padding:14px 18px;border-radius:14px;line-height:24px;background:#246A54;color:#FFFFFF;}
  .gev-primary-label{font-size:16px;line-height:24px;font-weight:500;margin-left:9px;white-space:nowrap;}
  .gev-secondary{display:flex;align-items:center;justify-content:center;width:100%;min-height:48px;margin-top:12px;padding:12px 16px;border:1rpx solid #D1DFD1;border-radius:14px;line-height:22px;background:#FFFFFF;color:#246A54;}
  .gev-secondary-label{font-size:15px;line-height:22px;margin-left:7px;}
  .gev-action-description{display:block;color:#7A8980;font-size:12px;line-height:21px;text-align:center;margin-top:10px;}
  .gev-preview-note{display:block;color:#98A198;font-size:11px;line-height:20px;text-align:center;margin-top:22px;}
</style>
