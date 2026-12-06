<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}" title="知情确认详情">
    <view class="guard-page"><view class="g-content">
      <view class="demo-banner"><uni-icons type="info" :size="14" color="#8C704D" /><text>演示数据 · 不会提交真实业务</text></view>

      <view v-if="session && elder" class="gcd-body">
        <view class="gcd-panel" :class="{ 'gcd-panel-pending': session.status === 'PENDING' }"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="22px 20px">
          <view class="gcd-top">
            <view class="gcd-type"><view class="gcd-icon" :class="{ 'gcd-icon-pending': session.status === 'PENDING' }"><uni-icons :type="session.status === 'PENDING' ? 'notification' : 'checkmarkempty'" :size="22" :color="session.status === 'PENDING' ? '#A66635' : '#507660'" /></view><text class="gcd-type-label">知情确认</text></view>
            <uni-tag :text="statusLabel" :customStyle="statusTagStyle" />
          </view>
          <text class="gcd-title">{{ elder.name }} · {{ session.scopes.map(c => scopeLabels[c]).join(' / ') }}</text>
          <text class="gcd-description">{{ session.status === 'PENDING' ? '等待老人本人在中控端完成确认，24 小时内有效。' : session.status === 'GRANTED' ? '老人已确认，付费子女已收回执。' : session.status === 'REVOKED' ? '老人已撤回本次共享授权。' : '请求超过 24 小时未确认，已自动失效。' }}</text>
        </uni-card></view>

        <view class="gcd-section-heading"><text>确认三步（PRD 10.4）</text></view>
        <view class="gcd-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="22px 15px 16px">
          <uni-steps :options="steps" :active="activeStep" direction="column" activeColor="#507660" />
          <view v-if="session.status === 'PENDING'" class="gcd-step-wait"><uni-icons type="info" :size="14" color="#8C704D" /><text>家属端不能代确认；可等待老人操作，或到期后重新发起。</text></view>
        </uni-card></view>

        <template v-if="session.status === 'GRANTED'">
          <view class="gcd-section-heading"><text>留痕记录</text></view>
          <view class="gcd-panel gcd-list-panel"><uni-list :border="false">
            <uni-list-item title="确认时间" :rightText="session.confirmedAt ? formatNow(session.confirmedAt) : '—'" />
            <uni-list-item title="确认端" :rightText="session.confirmChannel || '中控屏'" />
            <uni-list-item title="播报稿版本" :rightText="session.playbackVersion || '—'" />
            <uni-list-item title="识别结果" :rightText="session.recognizedText ? '「' + session.recognizedText + '」' : '—'" />
          </uni-list>
          <view class="gcd-evidence-note"><uni-icons type="info" :size="13" color="#98A198" /><text>不存音频；仅存时间、端、识别结果与播报稿版本，供回执与审计。</text></view></view>
        </template>

        <view class="gcd-actions">
          <button v-if="session.status === 'PENDING'" class="ss-reset-button gcd-primary" @tap="simulateConfirm"><uni-icons type="checkmarkempty" :size="20" color="#FFFFFF" /><text class="gcd-primary-label">演示模拟：老人说「我知道了」</text></button>
          <button v-else-if="session.status === 'GRANTED'" class="ss-reset-button gcd-secondary" @tap="simulateRevoke"><text class="gcd-secondary-label">演示模拟：老人撤回本次共享</text></button>
        </view>
      </view>
      <view v-else class="g-empty">确认会话不存在或已失效</view>
    </view></view>
  </s-layout>
</template>
<script>
  import { householdState, sessionById, elderById, scopeLabels, simulateHubConfirm, simulateHubRevoke } from '@/sheep/guard/household';
  import { goGuard } from '@/sheep/guard/demo';
  export default {
    data() { return { sessionId: null }; },
    onLoad(query) { this.sessionId = query?.id || null; },
    computed: {
      session() { return this.sessionId ? sessionById(this.sessionId) : householdState.consentSessions[0] || null; },
      elder() { return this.session ? elderById(this.session.elderId) : null; },
      scopeLabels() { return scopeLabels; },
      statusLabel() { return { PENDING: '待本人确认', GRANTED: '已确认', REVOKED: '已撤回', EXPIRED: '已过期' }[this.session?.status] || ''; },
      statusTagStyle() {
        const status = this.session?.status;
        const style = 'border:none;border-radius:7px;padding:4px 8px;font-size:12px;line-height:18px;';
        if (status === 'PENDING') return style + 'background:#FAF0E5;color:#9E6236;';
        if (status === 'GRANTED') return style + 'background:#EFF4EE;color:#507660;';
        return style + 'background:#F2F4F1;color:#98A198;';
      },
      activeStep() {
        const status = this.session?.status;
        if (status === 'GRANTED') return 3;
        if (status === 'PENDING') return 1;
        return 0;
      },
      steps() {
        return [
          { title: '中控语音播报授权内容', desc: this.session?.status === 'PENDING' ? '等待播报 · 播报稿 ' + (this.session.playbackVersion || 'v1.3') : '播报完成 · 播报稿 ' + (this.session.playbackVersion || 'v1.3') },
          { title: '老人说「我知道了」或按大按钮', desc: this.session?.status === 'PENDING' ? '等待老人操作' : '已完成 · ' + (this.session.confirmChannel || '中控语音') },
          { title: '付费子女收回执', desc: this.session?.status === 'GRANTED' ? '回执已送达' : '等待前两步完成' },
        ];
      },
    },
    methods: {
      go: goGuard,
      formatNow(ts) { const d = new Date(ts); const pad = n => String(n).padStart(2, '0'); return '今天 ' + pad(d.getHours()) + ':' + pad(d.getMinutes()); },
      simulateConfirm() { if (this.session && simulateHubConfirm(this.session.id)) uni.showToast({ title: '演示：中控已确认', icon: 'none' }); },
      simulateRevoke() {
        if (!this.session) return;
        const elder = this.elder;
        const code = this.session.scopes[0];
        if (elder && code && simulateHubRevoke(elder.id, code)) uni.showToast({ title: '演示：已撤回共享', icon: 'none' });
      },
    },
  };
</script>
<style lang="scss">
  @import "@/sheep/guard/styles/page.scss";
  .demo-banner{display:flex;align-items:center;gap:7px;background:#FAF3E7;border:1rpx solid #E8D9BC;border-radius:12px;padding:9px 13px;margin-bottom:12px;}
  .demo-banner text{color:#8C704D;font-size:12px;line-height:18px;}
  .gcd-body{padding-bottom:calc(30px + env(safe-area-inset-bottom));}
  .gcd-panel{background:#FFFFFF;border:1rpx solid #E3E9E0;border-radius:20px;overflow:hidden;box-shadow:0 3px 14px rgba(35,59,50,.02);}
  .gcd-panel-pending{border-color:#E8D4BD;}
  .gcd-list-panel{padding:4px 6px 10px;}
  .gcd-top{display:flex;align-items:center;justify-content:space-between;}
  .gcd-type{display:flex;align-items:center;}
  .gcd-icon{display:flex;align-items:center;justify-content:center;width:40px;height:40px;background:#EFF4EE;border-radius:13px;}
  .gcd-icon-pending{background:#FAF0E5;}
  .gcd-type-label{margin-left:10px;color:#7A8980;font-size:13px;line-height:22px;}
  .gcd-title{display:block;font-size:22px;font-weight:600;line-height:32px;color:#233B32;margin-top:18px;}
  .gcd-description{display:block;font-size:14px;line-height:24px;color:#7A8980;margin-top:8px;}
  .gcd-section-heading{padding:24px 3px 12px;font-size:14px;line-height:22px;font-weight:600;color:#536B5B;}
  .gcd-step-wait{display:flex;align-items:center;gap:7px;margin-top:14px;background:#FAF3E7;border-radius:10px;padding:10px 12px;}
  .gcd-step-wait text{color:#8C704D;font-size:12px;line-height:18px;}
  .gcd-evidence-note{display:flex;align-items:center;gap:6px;padding:10px 14px 6px;}
  .gcd-evidence-note text{color:#98A198;font-size:11px;line-height:17px;}
  .gcd-actions{margin-top:24px;}
  .gcd-primary{display:flex;align-items:center;justify-content:center;width:100%;min-height:52px;padding:14px 18px;border-radius:14px;line-height:24px;background:#246A54;color:#FFFFFF;}
  .gcd-primary-label{font-size:16px;line-height:24px;font-weight:500;margin-left:9px;white-space:nowrap;}
  .gcd-secondary{display:flex;align-items:center;justify-content:center;width:100%;min-height:48px;margin-top:12px;padding:12px 16px;border:1rpx solid #D1DFD1;border-radius:14px;line-height:22px;background:#FFFFFF;color:#246A54;}
  .gcd-secondary-label{font-size:15px;line-height:22px;}
</style>
