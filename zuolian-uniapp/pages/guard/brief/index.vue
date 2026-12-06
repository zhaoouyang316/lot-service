<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}" title="今日晨报">
    <view class="guard-page"><view class="g-content">
      <view class="demo-banner"><uni-icons type="info" :size="14" color="#8C704D" /><text>演示数据 · 不会提交真实业务</text></view>

      <view class="gb-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="22px 20px">
        <view class="gb-head">
          <view class="gb-head-icon"><uni-icons type="paperplane" :size="22" color="#246A54" /></view>
          <view class="gb-head-copy"><text class="gb-head-title">{{ brief.elderName }}的晨报</text><text class="gb-head-caption">{{ brief.generatedAt }} 自动生成 · 每天 07:30</text></view>
        </view>
        <view class="gb-scope-row">
          <button v-for="(label, key) in briefScopeLabels" :key="key" class="ss-reset-button gb-scope-chip" :class="{ 'gb-scope-chip-active': scope === key }" @tap="scope = key"><text>{{ label }}</text></button>
        </view>
      </uni-card></view>

      <view class="gb-section-heading"><text>事实摘要</text><text class="gb-heading-note">每条附来源与统计时间</text></view>
      <view class="gb-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="18px">
        <view v-for="item in visibleItems" :key="item.title" class="gb-item" :class="{ 'gb-item-link': item.route }" @tap="open(item)">
          <view class="gb-item-title-row"><view class="gb-item-scope-tag"><text>{{ briefScopeLabels[item.scope] }}</text></view><text class="gb-item-title">{{ item.title }}</text><uni-icons v-if="item.route" type="right" :size="14" color="#9FAAB3" /></view>
          <text class="gb-item-detail">{{ item.detail }}</text>
          <text class="gb-item-meta">来源：{{ item.source }} · 统计时段 {{ item.statTime }}</text>
        </view>
        <view v-if="!visibleItems.length" class="gb-empty-scope">该分类今日暂无内容</view>
      </uni-card></view>

      <template v-if="brief.gaps.length">
        <view class="gb-section-heading"><text>数据缺口说明</text></view>
        <view class="gb-panel gb-gap-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="16px 18px">
          <view v-for="gap in brief.gaps" :key="gap" class="gb-gap-row"><uni-icons type="info" :size="13" color="#8C704D" /><text>{{ gap }}</text></view>
          <text class="gb-gap-note">数据不足的部分如实说明，不生成「一切正常」</text>
        </uni-card></view>
      </template>

      <view class="gb-section-heading"><text>往期晨报</text></view>
      <view class="gb-panel gb-list-panel"><uni-list :border="false">
        <uni-list-item v-for="row in brief.history" :key="row.date" :title="row.date" :rightText="row.summary" :showArrow="false" />
      </uni-list>
      <view class="gb-history-note"><uni-icons type="info" :size="13" color="#98A198" /><text>同一日期版本变更可追溯（演示页暂只读）</text></view></view>
    </view></view>
  </s-layout>
</template>
<script>
  import { goGuard } from '@/sheep/guard/demo';
  import { demoBrief, briefScopeLabels } from '@/sheep/guard/brief';
  export default {
    data() { return { scope: 'SLEEP' }; },
    computed: {
      brief() { return demoBrief; },
      briefScopeLabels() { return briefScopeLabels; },
      visibleItems() { return demoBrief.items.filter(item => item.scope === this.scope); },
    },
    methods: {
      go: goGuard,
      open(item) { if (item.route) goGuard(item.route, item.routeQuery || {}); },
    },
  };
</script>
<style lang="scss">
  @import "@/sheep/guard/styles/page.scss";
  .demo-banner{display:flex;align-items:center;gap:7px;background:#FAF3E7;border:1rpx solid #E8D9BC;border-radius:12px;padding:9px 13px;margin-bottom:12px;}
  .demo-banner text{color:#8C704D;font-size:12px;line-height:18px;}
  .gb-panel{background:#FFFFFF;border:1rpx solid #E3E9E0;border-radius:20px;overflow:hidden;box-shadow:0 3px 14px rgba(35,59,50,.02);margin-bottom:4px;}
  .gb-list-panel{padding:4px 6px 8px;}
  .gb-head{display:flex;align-items:center;gap:13px;}
  .gb-head-icon{width:46px;height:46px;border-radius:14px;background:#EAF1E8;display:flex;align-items:center;justify-content:center;flex-shrink:0;}
  .gb-head-copy{flex:1;min-width:0;}
  .gb-head-title{display:block;font-size:20px;font-weight:600;color:#233B32;line-height:28px;}
  .gb-head-caption{display:block;font-size:12px;color:#6D7D74;margin-top:3px;}
  .gb-scope-row{display:flex;gap:8px;margin-top:18px;}
  .gb-scope-chip{flex:1;min-height:36px;border:1rpx solid #E3E9E0;border-radius:999px;background:#FFFFFF;color:#6D7D74;font-size:12px;line-height:18px;display:flex;align-items:center;justify-content:center;}
  .gb-scope-chip-active{background:#EAF1E8;color:#246A54;border-color:#9FBEAA;font-weight:600;}
  .gb-section-heading{display:flex;align-items:baseline;justify-content:space-between;padding:20px 3px 12px;font-size:14px;line-height:22px;font-weight:600;color:#536B5B;}
  .gb-heading-note{font-size:11px;color:#98A198;font-weight:400;}
  .gb-item{padding:13px 0;border-bottom:1rpx solid #EDF0F3;}
  .gb-item:last-of-type{border-bottom:0;}
  .gb-item-link:active{background:#F7FAF6;}
  .gb-item-title-row{display:flex;align-items:center;gap:8px;}
  .gb-item-scope-tag{background:#EEF2EC;color:#6D7D74;border-radius:5px;padding:2px 6px;font-size:10px;line-height:15px;flex-shrink:0;}
  .gb-item-title{flex:1;min-width:0;font-size:16px;font-weight:600;color:#233B32;line-height:23px;}
  .gb-item-detail{display:block;font-size:13px;color:#6D7D74;line-height:20px;margin-top:5px;}
  .gb-item-meta{display:block;font-size:11px;color:#98A198;line-height:17px;margin-top:5px;}
  .gb-empty-scope{text-align:center;color:#98A198;font-size:13px;padding:18px 0;}
  .gb-gap-row{display:flex;align-items:flex-start;gap:7px;padding:4px 0;}
  .gb-gap-row text{color:#8C704D;font-size:12px;line-height:19px;}
  .gb-gap-note{display:block;color:#98A198;font-size:11px;line-height:17px;margin-top:8px;}
  .gb-history-note{display:flex;align-items:center;gap:6px;padding:8px 14px 10px;}
  .gb-history-note text{color:#98A198;font-size:11px;line-height:17px;}
</style>
