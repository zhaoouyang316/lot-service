<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}" title="守护对象档案">
    <view class="guard-page"><view class="g-content">
      <view class="demo-banner"><uni-icons type="info" :size="14" color="#8C704D" /><text>演示数据 · 不会提交真实业务</text></view>

      <view v-if="elder" class="ge-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="22px 20px">
        <view class="ge-head">
          <view class="ge-avatar">{{ elder.name.slice(0, 1) }}</view>
          <view class="ge-head-copy"><text class="ge-name">{{ elder.name }}</text><text class="ge-caption">{{ elder.callName }} · {{ ageLabel }}</text></view>
        </view>
        <view class="ge-meta-row">
          <view class="ge-meta"><text class="ge-meta-value">{{ elder.deviceCount }}</text><text class="ge-meta-label">关联设备</text></view>
          <view class="ge-meta"><text class="ge-meta-value">{{ grantedCount }}</text><text class="ge-meta-label">已确认共享</text></view>
          <view class="ge-meta"><text class="ge-meta-value">{{ pendingCount }}</text><text class="ge-meta-label">待本人确认</text></view>
        </view>
      </uni-card></view>
      <view v-else class="g-empty">守护对象不存在或不可访问</view>

      <template v-if="elder">
        <view class="ge-section-heading"><text>档案信息</text></view>
        <view class="ge-panel ge-list-panel"><uni-list :border="false">
          <uni-list-item title="姓名" :rightText="elder.name" />
          <uni-list-item title="称呼" :rightText="elder.callName" />
          <uni-list-item title="生日" :rightText="elder.birthDate" :note="ageLabel + '（按生日计算，不固定保存）'" />
          <uni-list-item title="紧急联系人" :rightText="elder.contact" note="家属端展示脱敏号码" />
          <uni-list-item title="周期提醒" rightText="查看" note="服药、通话与记录提醒" :clickable="true" :showArrow="true" @click="go('reminder/index')" />
        </uni-list></view>

        <view class="ge-section-heading"><text>本人确认状态</text><text class="ge-heading-note">家属不能代签</text></view>
        <view class="ge-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="18px">
          <view class="ge-consent-row" v-for="s in elder.scopes" :key="s.code">
            <view class="ge-consent-copy"><text class="ge-consent-name">{{ scopeLabels[s.code] }}</text><text class="ge-consent-note">{{ scopeStatusLabels[s.status] }} · {{ s.time }}</text></view>
            <view class="ge-consent-tag" :class="'ge-consent-tag-' + s.status.toLowerCase()"><text>{{ scopeStatusLabels[s.status] }}</text></view>
          </view>
          <button class="ss-reset-button ge-link" @tap="go('consent/index', { elder: elder.id })"><uni-icons type="locked" :size="16" color="#246A54" /><text>前往授权中心查看详情</text></button>
        </uni-card></view>

        <text class="ge-footer-note">守护对象不占家庭成员位；档案编辑待后端建表后开放，本页不提供假提交。</text>
      </template>
    </view></view>
  </s-layout>
</template>
<script>
  import { goGuard } from '@/sheep/guard/demo';
  import { elderById, elderAge, scopeLabels, scopeStatusLabels } from '@/sheep/guard/household';
  export default {
    data() { return { elderId: null }; },
    onLoad(query) { this.elderId = query?.id || 'e1'; },
    computed: {
      elder() { return elderById(this.elderId); },
      ageLabel() { return elderAge(this.elder?.birthDate) || '—'; },
      scopeLabels() { return scopeLabels; },
      scopeStatusLabels() { return scopeStatusLabels; },
      grantedCount() { return this.elder ? this.elder.scopes.filter(s => s.status === 'GRANTED').length : 0; },
      pendingCount() { return this.elder ? this.elder.scopes.filter(s => s.status === 'PENDING').length : 0; },
    },
    methods: { go: goGuard },
  };
</script>
<style lang="scss">
  @import "@/sheep/guard/styles/page.scss";
  .demo-banner{display:flex;align-items:center;gap:7px;background:#FAF3E7;border:1rpx solid #E8D9BC;border-radius:12px;padding:9px 13px;margin-bottom:12px;}
  .demo-banner text{color:#8C704D;font-size:12px;line-height:18px;}
  .ge-panel{background:#FFFFFF;border:1rpx solid #E3E9E0;border-radius:20px;overflow:hidden;box-shadow:0 3px 14px rgba(35,59,50,.02);margin-bottom:4px;}
  .ge-list-panel{padding:4px 6px;}
  .ge-head{display:flex;align-items:center;gap:14px;}
  .ge-avatar{width:58px;height:58px;border-radius:50%;background:#F2EFE7;color:#8C704D;font-size:23px;font-weight:600;display:flex;align-items:center;justify-content:center;flex-shrink:0;}
  .ge-head-copy{flex:1;min-width:0;}
  .ge-name{display:block;font-size:20px;font-weight:600;color:#233B32;line-height:28px;}
  .ge-caption{display:block;font-size:13px;color:#6D7D74;margin-top:3px;}
  .ge-meta-row{display:flex;gap:10px;margin-top:18px;}
  .ge-meta{flex:1;background:#F1F5EF;border-radius:12px;padding:13px 10px;text-align:center;}
  .ge-meta-value{display:block;font-size:22px;font-weight:600;color:#233B32;line-height:30px;}
  .ge-meta-label{display:block;font-size:12px;color:#6D7D74;margin-top:2px;}
  .ge-section-heading{display:flex;align-items:baseline;justify-content:space-between;padding:22px 3px 12px;font-size:14px;line-height:22px;font-weight:600;color:#536B5B;}
  .ge-heading-note{font-size:11px;color:#98A198;font-weight:400;}
  .ge-consent-row{display:flex;align-items:center;justify-content:space-between;gap:12px;padding:11px 0;border-bottom:1rpx solid #EDF0F3;}
  .ge-consent-row:last-of-type{border-bottom:0;}
  .ge-consent-copy{flex:1;min-width:0;}
  .ge-consent-name{display:block;font-size:15px;font-weight:500;color:#233B32;line-height:22px;}
  .ge-consent-note{display:block;font-size:12px;color:#6D7D74;line-height:18px;margin-top:2px;}
  .ge-consent-tag{border-radius:6px;padding:3px 8px;font-size:11px;line-height:17px;background:#EEF2EC;color:#6D7D74;flex-shrink:0;}
  .ge-consent-tag-granted{background:#EAF1E8;color:#246A54;}
  .ge-consent-tag-pending{background:#FAF3E7;color:#8C704D;}
  .ge-consent-tag-revoked{background:#F2F4F1;color:#98A198;}
  .ge-link{display:flex;align-items:center;justify-content:center;gap:6px;min-height:44px;margin-top:14px;color:#246A54;font-size:14px;}
  .ge-footer-note{display:block;color:#98A198;font-size:11px;line-height:19px;margin-top:16px;text-align:center;}
</style>
