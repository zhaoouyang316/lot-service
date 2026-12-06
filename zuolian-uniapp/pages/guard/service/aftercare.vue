<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}" title="售后与服务">
    <view class="guard-page"><view class="g-content">
      <view class="demo-banner"><uni-icons type="info" :size="14" color="#8C704D" /><text>演示数据 · 不会提交真实业务</text></view>

      <view class="ga-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="18px">
        <view class="ga-head"><view class="ga-head-icon"><uni-icons type="phone" :size="22" color="#246A54" /></view><view class="ga-head-copy"><text class="ga-head-title">售后与服务</text><text class="ga-head-caption">工单 · 退款 · 回收与数据擦除</text></view></view>
      </uni-card></view>

      <view class="ga-section-heading"><text>维修工单</text></view>
      <view class="ga-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="18px">
        <view class="ga-case" v-for="wo in aftercare.workOrders" :key="wo.id">
          <view class="ga-case-top"><text class="ga-case-title">{{ wo.title }}</text><view class="ga-status-tag" :class="wo.status === 'OPEN' ? 'ga-status-tag-open' : ''"><text>{{ workOrderStatusLabels[wo.status] }}</text></view></view>
          <text class="ga-case-meta">{{ wo.id }} · {{ wo.createdAt }} 创建 · {{ wo.sla }}</text>
          <view class="ga-progress">
            <view class="ga-progress-step" v-for="(step, index) in wo.progress" :key="step">
              <view class="ga-progress-dot" :class="{ 'ga-progress-dot-done': index < wo.progress.length - 1 || wo.status !== 'OPEN' }" />
              <text class="ga-progress-text">{{ step }}</text>
            </view>
          </view>
        </view>
      </uni-card></view>

      <view class="ga-section-heading"><text>退款进度</text></view>
      <view class="ga-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="18px">
        <view class="ga-case" v-for="rf in aftercare.refunds" :key="rf.id">
          <view class="ga-case-top"><text class="ga-case-title">{{ rf.title }}</text><view class="ga-status-tag ga-status-tag-open"><text>{{ rf.status }}</text></view></view>
          <text class="ga-case-meta">{{ rf.id }} · {{ rf.amount }} · {{ rf.note }}</text>
          <view class="ga-progress">
            <view class="ga-progress-step" v-for="(step, index) in rf.progress" :key="step">
              <view class="ga-progress-dot" :class="{ 'ga-progress-dot-done': index === 0 }" />
              <text class="ga-progress-text">{{ step }}</text>
            </view>
          </view>
        </view>
      </uni-card></view>

      <view class="ga-section-heading"><text>回收与数据擦除</text></view>
      <view class="ga-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="18px">
        <text class="ga-recycle-device">{{ aftercare.recycling.device }}</text>
        <view class="ga-progress">
          <view class="ga-progress-step" v-for="(step, index) in aftercare.recycling.progress" :key="step">
            <view class="ga-progress-dot" :class="{ 'ga-progress-dot-done': index < aftercare.recycling.progress.length - 1 }" />
            <text class="ga-progress-text">{{ step }}</text>
          </view>
        </view>
        <view class="ga-recycle-note"><uni-icons type="info" :size="13" color="#8C704D" /><text>{{ aftercare.recycling.note }}</text></view>
      </uni-card></view>

      <view class="ga-actions">
        <button class="ss-reset-button ga-primary" @tap="createTicket"><uni-icons type="compose" :size="19" color="#FFFFFF" /><text class="ga-primary-label">提交售后工单</text></button>
      </view>
      <text class="ga-footer-note">演示：工单提交不会创建真实记录；金额与进度由服务端计算，退款成功不代表设备数据已清除。</text>
    </view></view>
  </s-layout>
</template>
<script>
  import { guardNotice } from '@/sheep/guard/demo';
  import { demoAftercare, workOrderStatusLabels } from '@/sheep/guard/service';
  export default {
    computed: {
      aftercare() { return demoAftercare; },
      workOrderStatusLabels() { return workOrderStatusLabels; },
    },
    methods: {
      notice: guardNotice,
      createTicket() { guardNotice('提交工单（演示）', '真实环境将创建工单并进入 SLA 流程：受理 → 处理 → 回访，结单必须填写结果。'); },
    },
  };
</script>
<style lang="scss">
  @import "@/sheep/guard/styles/page.scss";
  .demo-banner{display:flex;align-items:center;gap:7px;background:#FAF3E7;border:1rpx solid #E8D9BC;border-radius:12px;padding:9px 13px;margin-bottom:12px;}
  .demo-banner text{color:#8C704D;font-size:12px;line-height:18px;}
  .ga-panel{background:#FFFFFF;border:1rpx solid #E3E9E0;border-radius:20px;overflow:hidden;box-shadow:0 3px 14px rgba(35,59,50,.02);margin-bottom:4px;}
  .ga-head{display:flex;align-items:center;gap:13px;}
  .ga-head-icon{width:46px;height:46px;border-radius:14px;background:#EAF1E8;display:flex;align-items:center;justify-content:center;flex-shrink:0;}
  .ga-head-copy{flex:1;min-width:0;}
  .ga-head-title{display:block;font-size:19px;font-weight:600;color:#233B32;line-height:27px;}
  .ga-head-caption{display:block;font-size:12px;color:#6D7D74;margin-top:3px;}
  .ga-section-heading{padding:20px 3px 12px;font-size:14px;line-height:22px;font-weight:600;color:#536B5B;}
  .ga-case{padding:12px 0;border-bottom:1rpx solid #EDF0F3;}
  .ga-case:last-of-type{border-bottom:0;}
  .ga-case-top{display:flex;align-items:center;justify-content:space-between;gap:10px;}
  .ga-case-title{font-size:16px;font-weight:600;color:#233B32;line-height:23px;flex:1;min-width:0;}
  .ga-status-tag{background:#EFF4EE;color:#507660;border-radius:6px;padding:3px 8px;font-size:11px;line-height:16px;flex-shrink:0;}
  .ga-status-tag-open{background:#FAF3E7;color:#8C704D;}
  .ga-case-meta{display:block;font-size:11px;color:#98A198;line-height:17px;margin-top:4px;}
  .ga-progress{margin-top:10px;}
  .ga-progress-step{display:flex;align-items:flex-start;gap:8px;padding:3px 0;}
  .ga-progress-dot{width:8px;height:8px;border-radius:50%;background:#C9D2C9;margin-top:5px;flex-shrink:0;}
  .ga-progress-dot-done{background:#246A54;}
  .ga-progress-text{font-size:12px;color:#536B5B;line-height:19px;}
  .ga-recycle-device{display:block;font-size:15px;font-weight:600;color:#233B32;line-height:22px;}
  .ga-recycle-note{display:flex;align-items:flex-start;gap:7px;margin-top:12px;background:#FAF3E7;border-radius:10px;padding:10px 12px;}
  .ga-recycle-note text{color:#8C704D;font-size:11px;line-height:17px;}
  .ga-actions{margin-top:20px;}
  .ga-primary{display:flex;align-items:center;justify-content:center;width:100%;min-height:52px;padding:14px 18px;border-radius:14px;line-height:24px;background:#246A54;color:#FFFFFF;}
  .ga-primary-label{font-size:16px;line-height:24px;font-weight:500;margin-left:9px;}
  .ga-footer-note{display:block;color:#98A198;font-size:11px;line-height:19px;margin-top:16px;text-align:center;}
</style>
