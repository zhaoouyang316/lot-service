<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}" title="设备详情 · 睡眠监测">
    <view class="guard-page"><view class="g-content">
      <view class="demo-banner"><uni-icons type="info" :size="14" color="#8C704D" /><text>演示数据 · 品类模板预览（P-20），不会提交真实业务</text></view>

      <view class="gt-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="20px">
        <view class="gt-head">
          <view class="gt-head-icon"><image src="/static/guard/icons/bed.png" mode="aspectFit" class="gt-head-img" /></view>
          <view class="gt-head-copy"><view class="gt-name-row"><text class="gt-name">智能睡测仪</text><view class="gt-cat-tag"><text>睡眠监测</text></view></view><text class="gt-caption">爸爸 · 卧室 · 昨晚已监测</text></view>
          <view class="gt-status"><view class="gt-status-dot" /><text>在线</text></view>
        </view>
      </uni-card></view>

      <view class="gt-section-heading"><text>昨夜睡眠</text><text class="gt-heading-note">21:40 – 06:40 · 来源：压力传感</text></view>
      <view class="gt-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="20px">
        <view class="gt-sleep-summary">
          <view class="gt-sleep-stat"><text class="gt-sleep-value">7小时12分</text><text class="gt-sleep-label">在床时长</text></view>
          <view class="gt-sleep-stat"><text class="gt-sleep-value">2 次</text><text class="gt-sleep-label">起身</text></view>
          <view class="gt-sleep-stat"><text class="gt-sleep-value">31%</text><text class="gt-sleep-label">深睡占比</text></view>
        </view>
        <view class="gt-sleep-bar">
          <view v-for="(seg, i) in sleepSegments" :key="i" class="gt-sleep-seg" :class="'gt-sleep-seg-' + seg.type" :style="{ flex: String(seg.span) }" />
        </view>
        <view class="gt-sleep-legend">
          <view class="gt-sleep-legend-item"><view class="gt-legend-dot gt-legend-deep" /><text>深睡</text></view>
          <view class="gt-sleep-legend-item"><view class="gt-legend-dot gt-legend-light" /><text>浅睡</text></view>
          <view class="gt-sleep-legend-item"><view class="gt-legend-dot gt-legend-away" /><text>离床</text></view>
        </view>
        <view class="gt-sleep-events">
          <view class="gt-sleep-event"><view class="gt-event-dot" /><text>02:10 起身，5 分钟后回床</text></view>
          <view class="gt-sleep-event"><view class="gt-event-dot" /><text>04:35 起身，4 分钟后回床</text></view>
        </view>
      </uni-card></view>

      <view class="gt-section-heading"><text>实时体征</text><text class="gt-heading-note">非数值不覆盖 · 数据经本人知情确认共享</text></view>
      <view class="gt-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="20px">
        <view class="gt-vitals">
          <view class="gt-vital">
            <view class="gt-vital-label"><uni-icons type="heart" :size="16" color="#60836D" /><text>心率</text></view>
            <view class="gt-vital-value-row"><text class="gt-vital-value">68</text><text class="gt-vital-unit">次/分</text></view>
            <s-guard-ecg class="gt-vital-ecg" :value="68" />
          </view>
          <view class="gt-vital">
            <view class="gt-vital-label"><uni-icons type="sound" :size="16" color="#60836D" /><text>呼吸频率</text></view>
            <view class="gt-vital-value-row"><text class="gt-vital-value">15</text><text class="gt-vital-unit">次/分</text></view>
            <s-guard-ecg class="gt-vital-ecg" :value="15" />
          </view>
        </view>
      </uni-card></view>

      <view class="gt-section-heading"><text>近 7 日睡眠时长</text></view>
      <view class="gt-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="20px">
        <view class="gt-week">
          <view class="gt-day" v-for="d in week" :key="d.label">
            <view class="gt-day-bar-wrap"><view class="gt-day-bar" :style="{ height: d.height + 'px' }" :class="{ 'gt-day-bar-low': d.low }" /></view>
            <text class="gt-day-label">{{ d.label }}</text>
            <text class="gt-day-value">{{ d.value }}</text>
          </view>
        </view>
        <view v-if="week.some(d => d.low)" class="gt-week-note"><uni-icons type="info" :size="13" color="#8C704D" /><text>周五 5小时02分：入睡偏晚，仅作事实记录，不构成健康结论</text></view>
      </uni-card></view>

      <view class="gt-section-heading"><text>常用操作</text></view>
      <view class="gt-panel gt-list-panel"><uni-list :border="false">
        <uni-list-item title="开始一次快检" note="发起检测并等待报告" :clickable="true" :showArrow="true" @click="go('device/quick-check', { id: 'sample-bed' })" />
        <uni-list-item title="检测记录" note="历史报告与 7 日趋势" :clickable="true" :showArrow="true" @click="go('device/history', { id: 'sample-bed' })" />
        <uni-list-item title="设备设置" note="名称 · 房间 · 共享" :clickable="true" :showArrow="true" @click="go('device/settings', { id: 'sample-bed', name: '智能睡测仪', room: '卧室' })" />
      </uni-list></view>
    </view></view>
  </s-layout>
</template>
<script>
  import { goGuard } from '@/sheep/guard/demo';
  export default {
    data() {
      return {
        sleepSegments: [
          { type: 'light', span: 2 }, { type: 'deep', span: 3 }, { type: 'away', span: 0.4 }, { type: 'light', span: 2 },
          { type: 'deep', span: 2 }, { type: 'away', span: 0.3 }, { type: 'light', span: 2.3 },
        ],
        week: [
          { label: '一', value: '7.1h', height: 62 }, { label: '二', value: '6.8h', height: 58 },
          { label: '三', value: '7.4h', height: 66 }, { label: '四', value: '7.0h', height: 61 },
          { label: '五', value: '5.0h', height: 42, low: true }, { label: '六', value: '7.2h', height: 63 },
          { label: '日', value: '7.2h', height: 63 },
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
  .gt-sleep-bar{display:flex;height:16px;border-radius:8px;overflow:hidden;margin-top:16px;background:#F2F4F1;}
  .gt-sleep-seg-deep{background:#246A54;}
  .gt-sleep-seg-light{background:#7FB39A;}
  .gt-sleep-seg-away{background:#E8D4BD;}
  .gt-sleep-legend{display:flex;gap:14px;margin-top:10px;}
  .gt-sleep-legend-item{display:flex;align-items:center;gap:5px;}
  .gt-sleep-legend-item text{font-size:11px;color:#6D7D74;}
  .gt-legend-dot{width:8px;height:8px;border-radius:2px;}
  .gt-legend-deep{background:#246A54;}
  .gt-legend-light{background:#7FB39A;}
  .gt-legend-away{background:#E8D4BD;}
  .gt-sleep-events{margin-top:14px;}
  .gt-sleep-event{display:flex;align-items:center;gap:8px;padding:4px 0;}
  .gt-sleep-event text{font-size:12px;color:#536B5B;line-height:19px;}
  .gt-event-dot{width:6px;height:6px;border-radius:50%;background:#C89A6A;flex-shrink:0;}
  .gt-vitals{display:flex;gap:10px;}
  .gt-vital{flex:1;background:#F1F5EF;border-radius:12px;padding:14px 12px;min-width:0;}
  .gt-vital-label{display:flex;align-items:center;gap:6px;}
  .gt-vital-label text{font-size:12px;color:#6D7D74;}
  .gt-vital-value-row{display:flex;align-items:baseline;gap:4px;margin-top:6px;}
  .gt-vital-value{font-size:24px;font-weight:600;color:#233B32;}
  .gt-vital-unit{font-size:11px;color:#98A198;}
  .gt-vital-ecg{margin-top:8px;height:36px;}
  .gt-week{display:flex;gap:6px;justify-content:space-between;}
  .gt-day{flex:1;display:flex;flex-direction:column;align-items:center;gap:5px;min-width:0;}
  .gt-day-bar-wrap{height:66px;display:flex;align-items:flex-end;}
  .gt-day-bar{width:14px;border-radius:7px 7px 3px 3px;background:#7FB39A;}
  .gt-day-bar-low{background:#C89A6A;}
  .gt-day-label{font-size:11px;color:#6D7D74;}
  .gt-day-value{font-size:10px;color:#98A198;}
  .gt-week-note{display:flex;align-items:center;gap:7px;margin-top:12px;background:#FAF3E7;border-radius:10px;padding:9px 11px;}
  .gt-week-note text{color:#8C704D;font-size:11px;line-height:17px;}
</style>
