<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}" title="订阅与服务">
    <view class="guard-page"><view class="g-content">
      <view class="demo-banner"><uni-icons type="info" :size="14" color="#8C704D" /><text>演示数据 · 不会提交真实业务</text></view>

      <view class="gp-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="18px">
        <view class="gp-head"><view class="gp-head-icon"><uni-icons type="gift" :size="22" color="#246A54" /></view><view class="gp-head-copy"><text class="gp-head-title">为李家选择守护方案</text><text class="gp-head-caption">微信支付 · 不自动续费 · 到期前 7 天提醒</text></view></view>
        <view class="gp-cycle-row">
          <button class="ss-reset-button gp-cycle-chip" :class="{ 'gp-cycle-chip-active': cycle === 'month' }" @tap="cycle = 'month'"><text>按月付</text></button>
          <button class="ss-reset-button gp-cycle-chip" :class="{ 'gp-cycle-chip-active': cycle === 'year' }" @tap="cycle = 'year'"><text>按年付</text><text class="gp-cycle-save">约省 2 个月</text></button>
        </view>
        <button class="ss-reset-button gp-current-link" @tap="go('service/subscription')"><text>查看当前订阅与有效期</text><uni-icons type="right" :size="14" color="#8B9890" /></button>
      </uni-card></view>

      <view class="gp-panel gp-plan" v-for="plan in plans" :key="plan.id" :class="{ 'gp-plan-current': plan.current }"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="20px">
        <view class="gp-plan-top">
          <view class="gp-plan-title-row"><text class="gp-plan-name">{{ plan.name }}</text><view v-if="plan.current" class="gp-current-tag"><text>当前档位</text></view></view>
          <view class="gp-price-row">
            <text class="gp-price">¥{{ cycle === 'month' ? plan.monthPrice : plan.yearPrice }}</text>
            <text class="gp-unit">/ {{ cycle === 'month' ? '月' : '年' }}</text>
            <text v-if="cycle === 'year'" class="gp-month-avg">合 ¥{{ Math.floor(plan.yearPrice / 12) }}/月</text>
          </view>
        </view>
        <text class="gp-tagline">{{ plan.tagline }}</text>

        <view class="gp-group" v-for="group in plan.groups" :key="group.title">
          <view class="gp-group-heading"><text>{{ group.title }}</text></view>
          <view class="gp-benefit" v-for="b in group.items" :key="b"><uni-icons type="checkmarkempty" :size="13" color="#507660" /><text>{{ b }}</text></view>
        </view>
        <view v-if="plan.limits.length" class="gp-limits">
          <view class="gp-limit" v-for="l in plan.limits" :key="l"><uni-icons type="closeempty" :size="12" color="#98A198" /><text>{{ l }}</text></view>
        </view>

        <button class="ss-reset-button gp-plan-button" :class="{ 'gp-plan-button-current': plan.current }" :disabled="plan.current" @tap="buy(plan)"><text>{{ plan.current ? '当前所在档位' : plan.purchasable ? '选择 ' + plan.name + '（' + (cycle === 'month' ? '¥' + plan.monthPrice + '/月' : '¥' + plan.yearPrice + '/年') + '）' : '预约咨询' }}</text></button>
        <text class="gp-plan-note">{{ plan.note }}</text>
      </uni-card></view>

      <view class="gd-section-heading"><text>计费与退款说明</text></view>
      <view class="gp-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="18px">
        <view class="gp-billing-row" v-for="n in billingNotes" :key="n.label">
          <text class="gp-billing-label">{{ n.label }}</text>
          <text class="gp-billing-text">{{ n.text }}</text>
        </view>
        <view class="gp-billing-note"><uni-icons type="info" :size="13" color="#98A198" /><text>权益与价格以开通时快照为准；支付成功后立即生效，费用明细可在订单中查询。</text></view>
      </uni-card></view>

      <view class="gd-section-heading"><text>订单入口</text></view>
      <view class="gp-panel gp-order-entry"><uni-list :border="false">
        <uni-list-item title="我的订单" note="套餐订单、支付与配送进度（复用商城订单页）" :clickable="true" :showArrow="true" @click="openOrders" />
      </uni-list></view>
    </view></view>
  </s-layout>
</template>
<script>
  import { goGuard, guardNotice } from '@/sheep/guard/demo';
  import { demoPlans, billingNotes } from '@/sheep/guard/service';
  export default {
    data() { return { cycle: 'month' }; },
    computed: {
      plans() { return demoPlans; },
      billingNotes() { return billingNotes; },
    },
    methods: {
      go: goGuard,
      // G15 口径：订单复用现有商城订单页（只做纯跳转，不改商城逻辑）。
      openOrders() { uni.navigateTo({ url: '/pages/order/list' }); },
      buy(plan) {
        if (plan.current) return;
        if (!plan.purchasable) {
          guardNotice('预约咨询（演示）', plan.name + ' 含硬件租赁与上门服务：真实环境将引导客服回访确认可交付范围后再下单（不把尚不可交付的硬件放进可购计划）。');
          return;
        }
        const amount = this.cycle === 'month' ? '¥' + plan.monthPrice + '/月' : '¥' + plan.yearPrice + '/年';
        guardNotice('选择 ' + plan.name + '（演示）', '按 ' + amount + ' 预付。真实环境将拉起微信支付，支付成功后按价格快照开通权益；不自动续费。');
      },
    },
  };
</script>
<style lang="scss">
  @import "@/sheep/guard/styles/page.scss";
  .demo-banner{display:flex;align-items:center;gap:7px;background:#FAF3E7;border:1rpx solid #E8D9BC;border-radius:12px;padding:9px 13px;margin-bottom:12px;}
  .demo-banner text{color:#8C704D;font-size:12px;line-height:18px;}
  .gp-panel{background:#FFFFFF;border:1rpx solid #E3E9E0;border-radius:20px;overflow:hidden;box-shadow:0 3px 14px rgba(35,59,50,.02);margin-bottom:14px;}
  .gp-order-entry{padding:2px 6px;}
  .gp-plan-current{border-color:#9FBEAA;}
  .gd-section-heading{padding:20px 3px 12px;font-size:14px;line-height:22px;font-weight:600;color:#536B5B;}
  .gp-head{display:flex;align-items:center;gap:13px;}
  .gp-head-icon{width:46px;height:46px;border-radius:14px;background:#EAF1E8;display:flex;align-items:center;justify-content:center;flex-shrink:0;}
  .gp-head-copy{flex:1;min-width:0;}
  .gp-head-title{display:block;font-size:19px;font-weight:600;color:#233B32;line-height:27px;}
  .gp-head-caption{display:block;font-size:12px;color:#6D7D74;margin-top:3px;}
  .gp-cycle-row{display:flex;gap:9px;margin-top:16px;}
  .gp-cycle-chip{flex:1;display:flex;align-items:center;justify-content:center;gap:6px;min-height:40px;border:1rpx solid #E3E9E0;border-radius:999px;background:#FFFFFF;color:#6D7D74;font-size:14px;line-height:20px;}
  .gp-cycle-chip-active{background:#246A54;border-color:#246A54;color:#FFFFFF;font-weight:600;}
  .gp-cycle-save{font-size:10px;line-height:14px;color:#FAF3E7;background:rgba(255,255,255,.18);border-radius:999px;padding:1px 7px;}
  .gp-current-link{display:flex;align-items:center;justify-content:space-between;min-height:44px;margin-top:12px;border-top:1rpx solid #EDF0F3;color:#246A54;font-size:14px;padding-top:12px;}
  .gp-plan-top{display:flex;align-items:flex-start;justify-content:space-between;gap:12px;}
  .gp-plan-title-row{display:flex;align-items:center;gap:8px;flex-wrap:wrap;}
  .gp-plan-name{font-size:18px;font-weight:600;color:#233B32;line-height:26px;}
  .gp-current-tag{background:#EAF1E8;color:#246A54;border-radius:999px;padding:3px 9px;font-size:11px;line-height:16px;}
  .gp-price-row{display:flex;align-items:baseline;gap:4px;flex-shrink:0;}
  .gp-price{font-size:26px;font-weight:600;color:#246A54;}
  .gp-unit{font-size:12px;color:#6D7D74;}
  .gp-month-avg{font-size:11px;color:#98A198;margin-left:4px;}
  .gp-tagline{display:block;font-size:12px;color:#6D7D74;line-height:18px;margin-top:5px;}
  .gp-group{margin-top:14px;}
  .gp-group-heading{display:flex;align-items:center;gap:7px;background:#F1F5EF;border-radius:8px;padding:6px 10px;}
  .gp-group-heading text{font-size:12px;font-weight:600;color:#536B5B;line-height:18px;}
  .gp-benefit{display:flex;align-items:center;gap:7px;padding:6px 2px 0 10px;}
  .gp-benefit text{font-size:13px;color:#536B5B;line-height:20px;}
  .gp-limits{margin-top:12px;border-top:1rpx dashed #E3E9E0;padding-top:10px;}
  .gp-limit{display:flex;align-items:center;gap:6px;padding:3px 2px 0 2px;}
  .gp-limit text{font-size:11px;color:#98A198;line-height:17px;}
  .gp-plan-button{display:flex;align-items:center;justify-content:center;width:100%;min-height:46px;margin-top:16px;border:1rpx solid #246A54;border-radius:12px;background:#246A54;color:#FFFFFF;font-size:15px;line-height:22px;}
  .gp-plan-button-current{background:#F4F8F3;color:#6D7D74;border-color:#E3E9E0;}
  .gp-plan-note{display:block;font-size:11px;color:#98A198;line-height:17px;margin-top:9px;text-align:center;}
  .gp-billing-row{display:flex;gap:12px;padding:9px 0;border-bottom:1rpx solid #EDF0F3;}
  .gp-billing-row:last-of-type{border-bottom:0;}
  .gp-billing-label{width:120rpx;min-width:72px;font-size:13px;font-weight:600;color:#233B32;line-height:20px;flex-shrink:0;}
  .gp-billing-text{flex:1;min-width:0;font-size:13px;color:#536B5B;line-height:20px;}
  .gp-billing-note{display:flex;align-items:flex-start;gap:6px;margin-top:10px;background:#F4F6F2;border-radius:10px;padding:9px 11px;}
  .gp-billing-note text{color:#7A8980;font-size:11px;line-height:17px;}
</style>
