<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}" title="设备详情 · 健康评估垫">
    <view class="guard-page"><view class="g-content">
      <view class="demo-banner"><uni-icons type="info" :size="14" color="#8C704D" /><text>演示数据 · 品类模板预览（P-22），不会提交真实业务</text></view>

      <view class="gt-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="20px">
        <view class="gt-head">
          <view class="gt-head-icon"><image src="/static/guard/icons/pad.png" mode="aspectFit" class="gt-head-img" /></view>
          <view class="gt-head-copy"><view class="gt-name-row"><text class="gt-name">健康评估垫</text><view class="gt-cat-tag"><text>坐垫监测</text></view></view><text class="gt-caption">妈妈 · 客厅沙发 · 佩戴式检测</text></view>
          <view class="gt-status"><view class="gt-status-dot" /><text>在线</text></view>
        </view>
      </uni-card></view>

      <view class="gt-section-heading"><text>今日坐姿活动</text><text class="gt-heading-note">08:00 起统计 · 来源：压力阵列</text></view>
      <view class="gt-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="20px">
        <view class="gt-sleep-summary">
          <view class="gt-sleep-stat"><text class="gt-sleep-value">6小时32分</text><text class="gt-sleep-label">在座时长</text></view>
          <view class="gt-sleep-stat"><text class="gt-sleep-value">9 次</text><text class="gt-sleep-label">起身</text></view>
          <view class="gt-sleep-stat"><text class="gt-sleep-value">2 次</text><text class="gt-sleep-label">久坐提醒</text></view>
        </view>
        <view class="gt-sitting-time">
          <view class="gt-sitting-row" v-for="row in sittingRows" :key="row.period">
            <text class="gt-sitting-period">{{ row.period }}</text>
            <view class="gt-sitting-bar-wrap"><view class="gt-sitting-bar" :style="{ width: row.percent + '%' }" :class="{ 'gt-sitting-bar-warn': row.warn }" /></view>
            <text class="gt-sitting-value">{{ row.text }}</text>
          </view>
        </view>
        <view class="gt-sit-note"><uni-icons type="info" :size="13" color="#8C704D" /><text>14:00–15:10 连续在座 70 分钟触发久坐提醒（连续超 60 分钟即提醒，文案不做健康结论）</text></view>
      </uni-card></view>

      <view class="gt-section-heading"><text>体动信号</text><text class="gt-heading-note">只到状态级 · 不透出原始报文</text></view>
      <view class="gt-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="20px">
        <view class="gt-vitals">
          <view class="gt-vital">
            <view class="gt-vital-label"><uni-icons type="person" :size="16" color="#60836D" /><text>体动强度</text></view>
            <view class="gt-vital-value-row"><text class="gt-vital-value">平稳</text></view>
            <text class="gt-vital-note">近 1 小时体动幅度处于日常区间</text>
          </view>
          <view class="gt-vital">
            <view class="gt-vital-label"><uni-icons type="sound" :size="16" color="#60836D" /><text>微动信号</text></view>
            <view class="gt-vital-value-row"><text class="gt-vital-value">有</text></view>
            <text class="gt-vital-note">在座状态判定依据，微动消失即转「离座」</text>
          </view>
        </view>
      </uni-card></view>

      <view class="gt-section-heading"><text>常用操作</text></view>
      <view class="gt-panel gt-list-panel"><uni-list :border="false">
        <uni-list-item title="久坐提醒设置" note="阈值与接收人（周期提醒）" :clickable="true" :showArrow="true" @click="go('reminder/index')" />
        <uni-list-item title="检测记录" note="历史在座与起身统计" :clickable="true" :showArrow="true" @click="go('device/history', { id: 'sample-pad' })" />
        <uni-list-item title="设备设置" note="名称 · 房间 · 共享" :clickable="true" :showArrow="true" @click="go('device/settings', { id: 'sample-pad', name: '健康评估垫', room: '客厅' })" />
      </uni-list></view>
    </view></view>
  </s-layout>
</template>
<script>
  import { goGuard } from '@/sheep/guard/demo';
  export default {
    data() {
      return {
        sittingRows: [
          { period: '上午', percent: 34, text: '2.2 小时 · 起身 4 次' },
          { period: '午后', percent: 55, text: '2.9 小时 · 久坐提醒 2 次', warn: true },
          { period: '傍晚', percent: 24, text: '1.2 小时 · 起身 5 次' },
        ],
      };
    },
    methods: { go: goGuard },
  };
</script>
<style lang="scss">
  @import "@/sheep/guard/styles/page.scss";
  .demo-banner{display:flex;align-items:center;gap:7px;background:#FAF3E7;border:1rpx solid #E8D9BC;border-radius:12px;padding:9px 13px;margin-bottom:12px;}
  .demo-banner text{color:#8C704D;font-size:12px;line-height:18px;}
  .gt-panel{background:#FFFFFF;border:1rpx solid #E3E9E0;border-radius:20px;overflow:hidden;box-shadow:0 3px 14px rgba(35,59,50,.02);margin-bottom:4px;}
  .gt-list-panel{padding:4px 6px;}
  .gt-head{display:flex;align-items:center;gap:13px;}
  .gt-head-icon{width:46px;height:46px;border-radius:14px;background:#EAF1E8;display:flex;align-items:center;justify-content:center;flex-shrink:0;}
  .gt-head-img{width:27px;height:27px;}
  .gt-head-copy{flex:1;min-width:0;}
  .gt-name-row{display:flex;align-items:center;gap:8px;flex-wrap:wrap;}
  .gt-name{font-size:19px;font-weight:600;color:#233B32;line-height:27px;}
  .gt-cat-tag{background:#EAF1E8;color:#246A54;border-radius:999px;padding:3px 9px;font-size:11px;line-height:16px;}
  .gt-caption{display:block;font-size:12px;color:#6D7D74;margin-top:3px;}
  .gt-status{display:flex;align-items:center;gap:6px;color:#538A73;font-size:13px;flex-shrink:0;}
  .gt-status-dot{width:7px;height:7px;border-radius:50%;background:#5C9777;}
  .gt-section-heading{display:flex;align-items:baseline;justify-content:space-between;padding:20px 3px 12px;font-size:14px;line-height:22px;font-weight:600;color:#536B5B;}
  .gt-heading-note{font-size:11px;color:#98A198;font-weight:400;}
  .gt-sleep-summary{display:flex;gap:10px;}
  .gt-sleep-stat{flex:1;background:#F1F5EF;border-radius:12px;padding:13px 10px;text-align:center;}
  .gt-sleep-value{display:block;font-size:17px;font-weight:600;color:#233B32;line-height:24px;}
  .gt-sleep-label{display:block;font-size:11px;color:#6D7D74;margin-top:2px;}
  .gt-sitting-time{margin-top:16px;}
  .gt-sitting-row{display:flex;align-items:center;gap:10px;padding:7px 0;}
  .gt-sitting-period{width:52rpx;min-width:44px;font-size:12px;color:#6D7D74;flex-shrink:0;}
  .gt-sitting-bar-wrap{flex:1;height:10px;background:#F2F4F1;border-radius:5px;overflow:hidden;min-width:0;}
  .gt-sitting-bar{height:10px;border-radius:5px;background:#7FB39A;}
  .gt-sitting-bar-warn{background:#C89A6A;}
  .gt-sitting-value{font-size:11px;color:#98A198;flex-shrink:0;}
  .gt-sit-note{display:flex;align-items:flex-start;gap:7px;margin-top:10px;background:#FAF3E7;border-radius:10px;padding:9px 11px;}
  .gt-sit-note text{color:#8C704D;font-size:11px;line-height:17px;}
  .gt-vitals{display:flex;gap:10px;}
  .gt-vital{flex:1;background:#F1F5EF;border-radius:12px;padding:14px 12px;min-width:0;}
  .gt-vital-label{display:flex;align-items:center;gap:6px;}
  .gt-vital-label text{font-size:12px;color:#6D7D74;}
  .gt-vital-value-row{display:flex;align-items:baseline;gap:4px;margin-top:6px;}
  .gt-vital-value{font-size:22px;font-weight:600;color:#233B32;}
  .gt-vital-note{display:block;font-size:11px;color:#98A198;line-height:16px;margin-top:6px;}
</style>
