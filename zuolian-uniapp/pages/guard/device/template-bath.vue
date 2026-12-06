<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}" title="设备详情 · 浴室安全">
    <view class="guard-page"><view class="g-content">
      <view class="demo-banner"><uni-icons type="info" :size="14" color="#8C704D" /><text>演示数据 · 品类模板预览（P-21），不会提交真实业务</text></view>

      <view class="gt-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="20px">
        <view class="gt-head">
          <view class="gt-head-icon"><image src="/static/guard/icons/sos.png" mode="aspectFit" class="gt-head-img" /></view>
          <view class="gt-head-copy"><view class="gt-name-row"><text class="gt-name">浴室毫米波检测仪</text><view class="gt-cat-tag"><text>浴室安全</text></view></view><text class="gt-caption">爸爸 · 浴室 · 检测运行中</text></view>
          <view class="gt-status"><view class="gt-status-dot" /><text>在线</text></view>
        </view>
      </uni-card></view>

      <view class="gt-panel gt-safe-hero"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="26px 20px">
        <view class="gt-safe-icon"><uni-icons type="checkmarkempty" :size="30" color="#246A54" /></view>
        <text class="gt-safe-title">今日无跌倒事件</text>
        <text class="gt-safe-caption">检测持续运行 · 今日在浴 18 分钟 · 无人滞留提醒 0 次</text>
        <view class="gt-safe-meta">
          <view class="gt-safe-meta-item"><text class="gt-safe-meta-value">28 分钟</text><text class="gt-safe-meta-label">今日最长在浴</text></view>
          <view class="gt-safe-meta-item"><text class="gt-safe-meta-value">0 条</text><text class="gt-safe-meta-label">近 7 日事件</text></view>
          <view class="gt-safe-meta-item"><text class="gt-safe-meta-value">3 人</text><text class="gt-safe-meta-label">事件接收家人</text></view>
        </view>
      </uni-card></view>

      <view class="gt-privacy-card">
        <view class="gt-privacy-head"><uni-icons type="locked" :size="15" color="#8C704D" /><text>隐私说明</text></view>
        <view class="gt-privacy-row"><uni-icons type="closeempty" :size="12" color="#8C704D" /><text>无摄像头：不采集任何画面与照片</text></view>
        <view class="gt-privacy-row"><uni-icons type="checkmarkempty" :size="12" color="#507660" /><text>使用毫米波雷达检测人体姿态变化，仅输出「跌倒/滞留」事件结论</text></view>
        <view class="gt-privacy-row"><uni-icons type="checkmarkempty" :size="12" color="#507660" /><text>事件通知只发给知情确认范围内的事件接收人</text></view>
      </view>

      <view class="gt-section-heading"><text>事件规则</text></view>
      <view class="gt-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="18px">
        <view class="gt-rule-row"><text class="gt-rule-name">跌倒检测</text><text class="gt-rule-value">检测到即推送 L3 紧急事件，10 分钟无人接手自动呼叫下一位</text></view>
        <view class="gt-rule-row"><text class="gt-rule-name">滞留提醒</text><text class="gt-rule-value">在浴超过 40 分钟触发 L2 关注提醒（时长可配）</text></view>
        <view class="gt-rule-row"><text class="gt-rule-name">设备离线</text><text class="gt-rule-value">超过 1 小时离线通知管理员（避免误把离线当安全）</text></view>
        <text class="gt-rule-note">分级与升级链为 PRD 11 章口径演示；平台不代拨 120。</text>
      </uni-card></view>

      <view class="gt-section-heading"><text>常用操作</text></view>
      <view class="gt-panel gt-list-panel"><uni-list :border="false">
        <uni-list-item title="事件接收人" note="谁会收到跌倒与滞留提醒" :clickable="true" :showArrow="true" @click="go('family/index')" />
        <uni-list-item title="设备设置" note="名称 · 房间 · 共享" :clickable="true" :showArrow="true" @click="go('device/settings', { id: 'sample-bath', name: '浴室毫米波检测仪', room: '浴室' })" />
        <uni-list-item title="帮助与客服" note="检测原理与安装位置建议" :clickable="true" :showArrow="true" @click="go('service/help')" />
      </uni-list></view>
    </view></view>
  </s-layout>
</template>
<script>
  import { goGuard } from '@/sheep/guard/demo';
  export default { methods: { go: goGuard } };
</script>
<style lang="scss">
  @import "@/sheep/guard/styles/page.scss";
  .demo-banner{display:flex;align-items:center;gap:7px;background:#FAF3E7;border:1rpx solid #E8D9BC;border-radius:12px;padding:9px 13px;margin-bottom:12px;}
  .demo-banner text{color:#8C704D;font-size:12px;line-height:18px;}
  .gt-panel{background:#FFFFFF;border:1rpx solid #E3E9E0;border-radius:20px;overflow:hidden;box-shadow:0 3px 14px rgba(35,59,50,.02);margin-bottom:14px;}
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
  .gt-safe-hero{text-align:center;border-color:#9FBEAA;}
  .gt-safe-icon{width:64px;height:64px;border-radius:50%;background:#EAF1E8;display:flex;align-items:center;justify-content:center;margin:0 auto;}
  .gt-safe-title{display:block;font-size:21px;font-weight:600;color:#233B32;line-height:30px;margin-top:14px;}
  .gt-safe-caption{display:block;font-size:12px;color:#6D7D74;line-height:19px;margin-top:6px;}
  .gt-safe-meta{display:flex;gap:10px;margin-top:18px;}
  .gt-safe-meta-item{flex:1;background:#F1F5EF;border-radius:12px;padding:11px 8px;text-align:center;}
  .gt-safe-meta-value{display:block;font-size:16px;font-weight:600;color:#233B32;line-height:23px;}
  .gt-safe-meta-label{display:block;font-size:11px;color:#6D7D74;margin-top:2px;}
  .gt-privacy-card{margin-bottom:14px;background:#FAF3E7;border:1rpx solid #E8D9BC;border-radius:16px;padding:14px 15px;}
  .gt-privacy-head{display:flex;align-items:center;gap:7px;margin-bottom:9px;}
  .gt-privacy-head text{color:#8C704D;font-size:12px;font-weight:600;line-height:18px;}
  .gt-privacy-row{display:flex;align-items:flex-start;gap:7px;padding:3px 0;}
  .gt-privacy-row text{color:#7A6A50;font-size:11px;line-height:17px;}
  .gt-rule-row{display:flex;align-items:flex-start;gap:12px;padding:10px 0;border-bottom:1rpx solid #EDF0F3;}
  .gt-rule-row:last-of-type{border-bottom:0;}
  .gt-rule-name{width:88rpx;min-width:76px;font-size:14px;font-weight:600;color:#233B32;line-height:21px;flex-shrink:0;}
  .gt-rule-value{flex:1;min-width:0;font-size:12px;color:#536B5B;line-height:19px;}
  .gt-rule-note{display:block;font-size:11px;color:#98A198;line-height:17px;margin-top:10px;}
</style>
