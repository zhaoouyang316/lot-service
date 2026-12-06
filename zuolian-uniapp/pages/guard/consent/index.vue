<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}" title="授权中心">
    <view class="guard-page"><view class="g-content">
      <view class="demo-banner"><uni-icons type="info" :size="14" color="#8C704D" /><text>演示数据 · 不会提交真实业务</text></view>

      <view class="gc-elder-tabs">
        <button v-for="e in elders" :key="e.id" class="ss-reset-button gc-elder-tab" :class="{ 'gc-elder-tab-active': e.id === currentElderId }" @tap="currentElderId = e.id"><text>{{ e.name }}</text></button>
      </view>

      <template v-if="elder">
        <view class="gc-redline-note"><uni-icons type="locked" :size="14" color="#8C704D" /><text>家属只能查看状态或发起确认请求；同意与撤回只能由{{ elder.name }}本人在中控端完成，不能代签。</text></view>

        <view class="gc-section-heading"><text>三档授权</text><text class="gc-heading-note">{{ elder.name }} · 中控端设置</text></view>
        <view class="gc-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="18px">
          <view class="gc-tier-row" v-for="tier in tierRows" :key="tier.code">
            <view class="gc-tier-copy">
              <view class="gc-tier-title-row"><text class="gc-tier-name">{{ consentTierLabels[tier.code] }}</text><view v-if="tier.code === 'SERVICE'" class="gc-required-tag"><text>必需</text></view></view>
              <text class="gc-tier-note">{{ consentTierHints[tier.code] }}</text>
            </view>
            <view class="gc-tier-tag" :class="tier.value === 'GRANTED' ? 'gc-tier-tag-on' : ''"><text>{{ tier.value === 'GRANTED' ? '已同意' : '未开启' }}</text></view>
          </view>
        </uni-card></view>

        <view class="gc-section-heading"><text>健康数据共享范围</text><text class="gc-heading-note">逐项授权 · 可撤回</text></view>
        <view class="gc-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="18px">
          <view class="gc-scope-row" v-for="s in elder.scopes" :key="s.code" @tap="openScope(s)">
            <view class="gc-tier-copy">
              <text class="gc-tier-name">{{ scopeLabels[s.code] }}</text>
              <text class="gc-scope-note">{{ scopeStatusLabels[s.status] }} · {{ s.time }}</text>
              <text v-if="s.status === 'REVOKED'" class="gc-scope-revoked-note">已撤回：家属端不再展示该项数据（空值 + 引导），不显示历史旧值</text>
            </view>
            <view class="gc-tier-tag" :class="s.status === 'GRANTED' ? 'gc-tier-tag-on' : s.status === 'PENDING' ? 'gc-tier-tag-pending' : 'gc-tier-tag-off'"><text>{{ scopeStatusLabels[s.status] }}</text></view>
          </view>
        </uni-card></view>

        <template v-if="latestSession">
          <view class="gc-section-heading"><text>知情确认进行中</text></view>
          <view class="gc-panel gc-session-panel" @tap="go('consent/detail', { id: latestSession.id })">
            <view class="gc-session-row">
              <view class="gc-session-icon" :class="{ 'gc-session-icon-pending': latestSession.status === 'PENDING' }"><uni-icons :type="latestSession.status === 'PENDING' ? 'notification' : 'checkmarkempty'" :size="20" :color="latestSession.status === 'PENDING' ? '#8C704D' : '#246A54'" /></view>
              <view class="gc-session-copy">
                <text class="gc-session-title">{{ elder.name }} · {{ latestSession.scopes.map(c => scopeLabels[c]).join(' / ') }}</text>
                <text class="gc-session-note">{{ sessionStatusLabel + (latestSession.status === 'PENDING' ? ' · 24 小时内有效，过期自动失效' : '') }}</text>
              </view>
              <uni-icons type="right" :size="15" color="#9FAAB3" />
            </view>
          </view>
        </template>

        <view class="gc-hub-card">
          <view class="gc-hub-head"><uni-icons type="compose" :size="15" color="#8C704D" /><text>演示模拟 · 中控端（仅原型可见）</text></view>
          <view class="gc-hub-actions">
            <button class="ss-reset-button gc-hub-button" :disabled="!pendingSession" @tap="simulateConfirm"><text>{{ pendingSession ? '模拟老人说「我知道了」' : '暂无待确认请求' }}</text></button>
            <button class="ss-reset-button gc-hub-button" :disabled="!grantedScope" @tap="simulateRevoke"><text>{{ grantedScope ? '模拟老人撤回 ' + scopeLabels[grantedScope.code] : '暂无可撤回共享' }}</text></button>
          </view>
          <text class="gc-hub-note">真实环境：中控语音播报 → 老人说「我知道了」或按大按钮 → 付费子女收回执，全程留痕。</text>
        </view>
      </template>
    </view></view>
  </s-layout>
</template>
<script>
  import { goGuard, guardNotice } from '@/sheep/guard/demo';
  import { householdState, elderById, consentTierLabels, consentTierHints, scopeLabels, scopeStatusLabels, startConsentSession, simulateHubConfirm, simulateHubRevoke } from '@/sheep/guard/household';
  export default {
    data() { return { currentElderId: 'e1' }; },
    onLoad(query) { if (query?.elder) this.currentElderId = query.elder; },
    computed: {
      elders() { return householdState.elders; },
      elder() { return elderById(this.currentElderId) || householdState.elders[0]; },
      consentTierLabels() { return consentTierLabels; },
      consentTierHints() { return consentTierHints; },
      scopeLabels() { return scopeLabels; },
      scopeStatusLabels() { return scopeStatusLabels; },
      tierRows() {
        const elder = this.elder;
        if (!elder) return [];
        return Object.keys(elder.tiers).map(code => ({ code, value: elder.tiers[code] }));
      },
      sessions() { return householdState.consentSessions.filter(s => s.elderId === this.currentElderId); },
      latestSession() { return this.sessions[this.sessions.length - 1] || null; },
      pendingSession() { return this.sessions.find(s => s.status === 'PENDING') || null; },
      grantedScope() { return this.elder ? this.elder.scopes.find(s => s.status === 'GRANTED') : null; },
      sessionStatusLabel() {
        const labels = { PENDING: '等待本人确认', GRANTED: '已确认', EXPIRED: '已过期', REVOKED: '已撤回' };
        return labels[this.latestSession?.status] || '';
      },
    },
    methods: {
      go: goGuard,
      openScope(scope) {
        if (scope.status === 'GRANTED') { guardNotice('不能代为关闭', '老人已确认共享的数据，只能由 ' + this.elder.name + ' 本人在中控端撤回；家属端无法远程开关。'); return; }
        const created = startConsentSession(this.elder.id, [scope.code]);
        if (created) uni.showToast({ title: '演示：确认请求已发起', icon: 'none' });
        else guardNotice('已有进行中的请求', '同一守护对象同时只保留一个待确认请求，请等待本人确认或过期后再发起。');
      },
      simulateConfirm() {
        if (this.pendingSession && simulateHubConfirm(this.pendingSession.id)) uni.showToast({ title: '演示：中控已确认', icon: 'none' });
      },
      simulateRevoke() {
        if (this.grantedScope && simulateHubRevoke(this.elder.id, this.grantedScope.code)) uni.showToast({ title: '演示：已撤回共享', icon: 'none' });
      },
    },
  };
</script>
<style lang="scss">
  @import "@/sheep/guard/styles/page.scss";
  .demo-banner{display:flex;align-items:center;gap:7px;background:#FAF3E7;border:1rpx solid #E8D9BC;border-radius:12px;padding:9px 13px;margin-bottom:12px;}
  .demo-banner text{color:#8C704D;font-size:12px;line-height:18px;}
  .gc-elder-tabs{display:flex;gap:9px;margin-bottom:14px;}
  .gc-elder-tab{flex:1;min-height:42px;border:1rpx solid #E3E9E0;border-radius:999px;background:#FFFFFF;color:#6D7D74;font-size:14px;line-height:20px;display:flex;align-items:center;justify-content:center;}
  .gc-elder-tab-active{background:#246A54;border-color:#246A54;color:#FFFFFF;font-weight:600;}
  .gc-redline-note{display:flex;align-items:flex-start;gap:7px;background:#FAF3E7;border:1rpx solid #E8D9BC;border-radius:12px;padding:10px 13px;margin-bottom:14px;}
  .gc-redline-note text{color:#8C704D;font-size:12px;line-height:19px;}
  .gc-section-heading{display:flex;align-items:baseline;justify-content:space-between;padding:20px 3px 12px;font-size:14px;line-height:22px;font-weight:600;color:#536B5B;}
  .gc-heading-note{font-size:11px;color:#98A198;font-weight:400;}
  .gc-panel{background:#FFFFFF;border:1rpx solid #E3E9E0;border-radius:20px;overflow:hidden;box-shadow:0 3px 14px rgba(35,59,50,.02);}
  .gc-tier-row,.gc-scope-row{display:flex;align-items:center;justify-content:space-between;gap:12px;padding:12px 0;border-bottom:1rpx solid #EDF0F3;}
  .gc-tier-row:last-of-type,.gc-scope-row:last-of-type{border-bottom:0;}
  .gc-tier-copy{flex:1;min-width:0;}
  .gc-tier-title-row{display:flex;align-items:center;gap:7px;}
  .gc-tier-name{font-size:15px;font-weight:500;color:#233B32;line-height:22px;}
  .gc-tier-note{display:block;font-size:12px;color:#6D7D74;line-height:18px;margin-top:2px;}
  .gc-scope-note{display:block;font-size:12px;color:#6D7D74;line-height:18px;margin-top:2px;}
  .gc-scope-revoked-note{display:block;font-size:11px;color:#98A198;line-height:17px;margin-top:2px;}
  .gc-required-tag{background:#EEF2EC;color:#6D7D74;border-radius:5px;padding:1px 6px;font-size:10px;line-height:15px;}
  .gc-tier-tag{border-radius:6px;padding:3px 9px;font-size:11px;line-height:17px;background:#F2F4F1;color:#98A198;flex-shrink:0;}
  .gc-tier-tag-on{background:#EAF1E8;color:#246A54;}
  .gc-tier-tag-pending{background:#FAF3E7;color:#8C704D;}
  .gc-tier-tag-off{background:#F2F4F1;color:#98A198;}
  .gc-session-panel{margin-top:0;}
  .gc-session-row{display:flex;align-items:center;gap:12px;padding:16px 18px;}
  .gc-session-icon{width:40px;height:40px;border-radius:13px;background:#EAF1E8;display:flex;align-items:center;justify-content:center;flex-shrink:0;}
  .gc-session-icon-pending{background:#FAF3E7;}
  .gc-session-copy{flex:1;min-width:0;}
  .gc-session-title{display:block;font-size:15px;font-weight:600;color:#233B32;line-height:22px;}
  .gc-session-note{display:block;font-size:12px;color:#6D7D74;line-height:18px;margin-top:3px;}
  .gc-hub-card{margin-top:20px;background:#FAF3E7;border:1rpx solid #E8D9BC;border-radius:16px;padding:14px 15px;}
  .gc-hub-head{display:flex;align-items:center;gap:7px;margin-bottom:10px;}
  .gc-hub-head text{color:#8C704D;font-size:12px;font-weight:600;line-height:18px;}
  .gc-hub-actions{display:flex;gap:9px;}
  .gc-hub-button{flex:1;min-height:40px;border:1rpx solid #E0CFAF;border-radius:10px;background:#FFFDF7;color:#8C704D;font-size:12px;line-height:18px;padding:8px 10px;}
  .gc-hub-button[disabled]{color:#BBA88C;}
  .gc-hub-note{display:block;color:#A08B6B;font-size:11px;line-height:17px;margin-top:10px;}
</style>
