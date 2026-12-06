<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}" title="家庭服务">
    <view class="guard-page"><view class="g-content">
      <view class="demo-banner"><uni-icons type="info" :size="14" color="#8C704D" /><text>演示数据 · 不会提交真实业务</text></view>

      <view class="gs-panel gs-current"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="22px 20px">
        <view class="gs-head">
          <view class="gs-head-icon"><uni-icons type="medal" :size="22" color="#246A54" /></view>
          <view class="gs-head-copy"><text class="gs-head-title">{{ sub.plan }}</text><text class="gs-head-caption">¥{{ sub.price }}/{{ sub.unit }} · 付费决策人：{{ sub.payer }}</text></view>
          <view class="gs-valid-tag"><text>生效中</text></view>
        </view>
        <view class="gs-valid-row">
          <view class="gs-valid-block"><text class="gs-valid-value">{{ sub.validUntil }}</text><text class="gs-valid-label">有效期至</text></view>
          <view class="gs-valid-block"><text class="gs-valid-value">{{ sub.graceDays }} 天</text><text class="gs-valid-label">到期宽限期</text></view>
          <view class="gs-valid-block"><text class="gs-valid-value">{{ sub.price }}</text><text class="gs-valid-label">{{ sub.unit }}付（微信支付）</text></view>
        </view>
        <view class="gs-renew-note"><uni-icons type="notification" :size="13" color="#8C704D" /><text>到期前 7 天提醒续费（不自动扣费）；续费可选 {{ sub.nextCyclePrice }}</text></view>
      </uni-card></view>

      <view class="gs-section-heading"><text>当前权益</text></view>
      <view class="gs-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="18px">
        <view class="gs-benefit" v-for="b in sub.benefits" :key="b"><uni-icons type="checkmarkempty" :size="13" color="#507660" /><text>{{ b }}</text></view>
      </uni-card></view>

      <view class="gs-section-heading"><text>到期与停用说明</text></view>
      <view class="gs-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="18px">
        <view class="gs-note-row"><uni-icons type="info" :size="13" color="#8C704D" /><text>{{ sub.retentionNote }}</text></view>
        <view class="gs-note-row"><uni-icons type="info" :size="13" color="#98A198" /><text>续费不默认勾选；停用前会确认对每位成员通知的影响</text></view>
      </uni-card></view>

      <view class="gs-actions">
        <button class="ss-reset-button gs-primary" @tap="renew"><text class="gs-primary-label">续费 {{ sub.plan }}</text></button>
        <button class="ss-reset-button gs-secondary" @tap="go('service/plan')"><text class="gs-secondary-label">查看可购方案</text></button>
        <button class="ss-reset-button gs-secondary gs-secondary-muted" @tap="stop"><text class="gs-secondary-label">申请停用</text></button>
      </view>
      <text class="gs-footer-note">演示：续费/停用不会提交真实变更；真实环境由支付与权益系统驱动。</text>
    </view></view>
  </s-layout>
</template>
<script>
  import { goGuard, guardNotice } from '@/sheep/guard/demo';
  import { demoSubscription } from '@/sheep/guard/service';
  export default {
    computed: { sub() { return demoSubscription; } },
    methods: {
      go: goGuard,
      renew() { guardNotice('续费（演示）', '真实环境将跳转支付并延长有效期；不自动续费。'); },
      stop() {
        uni.showModal({
          title: '申请停用（演示）', content: '停用后实时数据与快检暂停（软停服，不自动解绑）；数据只读保留 30 天。确认了解影响？',
          confirmText: '了解了', showCancel: true,
          success: ({ confirm }) => { if (confirm) uni.showToast({ title: '演示：停用申请已登记', icon: 'none' }); },
        });
      },
    },
  };
</script>
<style lang="scss">
  @import "@/sheep/guard/styles/page.scss";
  .demo-banner{display:flex;align-items:center;gap:7px;background:#FAF3E7;border:1rpx solid #E8D9BC;border-radius:12px;padding:9px 13px;margin-bottom:12px;}
  .demo-banner text{color:#8C704D;font-size:12px;line-height:18px;}
  .gs-panel{background:#FFFFFF;border:1rpx solid #E3E9E0;border-radius:20px;overflow:hidden;box-shadow:0 3px 14px rgba(35,59,50,.02);margin-bottom:4px;}
  .gs-current{margin-bottom:4px;border-color:#9FBEAA;}
  .gs-head{display:flex;align-items:center;gap:13px;}
  .gs-head-icon{width:46px;height:46px;border-radius:14px;background:#EAF1E8;display:flex;align-items:center;justify-content:center;flex-shrink:0;}
  .gs-head-copy{flex:1;min-width:0;}
  .gs-head-title{display:block;font-size:19px;font-weight:600;color:#233B32;line-height:27px;}
  .gs-head-caption{display:block;font-size:12px;color:#6D7D74;margin-top:3px;}
  .gs-valid-tag{background:#EAF1E8;color:#246A54;border-radius:999px;padding:4px 10px;font-size:11px;line-height:16px;flex-shrink:0;}
  .gs-valid-row{display:flex;gap:10px;margin-top:18px;}
  .gs-valid-block{flex:1;background:#F1F5EF;border-radius:12px;padding:13px 10px;text-align:center;}
  .gs-valid-value{display:block;font-size:17px;font-weight:600;color:#233B32;line-height:24px;}
  .gs-valid-label{display:block;font-size:11px;color:#6D7D74;margin-top:2px;}
  .gs-section-heading{padding:20px 3px 12px;font-size:14px;line-height:22px;font-weight:600;color:#536B5B;}
  .gs-benefit{display:flex;align-items:center;gap:7px;padding:5px 0;}
  .gs-benefit text{font-size:13px;color:#536B5B;line-height:20px;}
  .gs-note-row{display:flex;align-items:flex-start;gap:7px;padding:4px 0;}
  .gs-note-row text{font-size:12px;color:#6D7D74;line-height:19px;}
  .gs-renew-note{display:flex;align-items:flex-start;gap:7px;margin-top:14px;background:#FAF3E7;border-radius:10px;padding:10px 12px;}
  .gs-renew-note text{color:#8C704D;font-size:11px;line-height:17px;}
  .gs-actions{margin-top:22px;}
  .gs-primary{display:flex;align-items:center;justify-content:center;width:100%;min-height:52px;padding:14px 18px;border-radius:14px;line-height:24px;background:#246A54;color:#FFFFFF;}
  .gs-primary-label{font-size:16px;line-height:24px;font-weight:500;}
  .gs-secondary{display:flex;align-items:center;justify-content:center;width:100%;min-height:48px;margin-top:12px;padding:12px 16px;border:1rpx solid #D1DFD1;border-radius:14px;line-height:22px;background:#FFFFFF;color:#246A54;}
  .gs-secondary-muted{color:#6D7D74;border-color:#E3E9E0;}
  .gs-secondary-label{font-size:15px;line-height:22px;}
  .gs-footer-note{display:block;color:#98A198;font-size:11px;line-height:19px;margin-top:16px;text-align:center;}
</style>
