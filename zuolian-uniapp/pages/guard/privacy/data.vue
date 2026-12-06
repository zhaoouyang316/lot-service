<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}" title="隐私数据与注销">
    <view class="guard-page"><view class="g-content">
      <view class="demo-banner"><uni-icons type="info" :size="14" color="#8C704D" /><text>演示数据 · 不会提交真实业务</text></view>

      <view class="gd-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="18px">
        <view class="gd-head"><view class="gd-head-icon"><uni-icons type="locked" :size="22" color="#246A54" /></view><view class="gd-head-copy"><text class="gd-head-title">你的数据，你的决定</text><text class="gd-head-caption">导出 · 删除授权 · 注销分开处理</text></view></view>
      </uni-card></view>

      <view class="gd-section-heading"><text>数据导出</text><text class="gd-heading-note">每月限 3 次</text></view>
      <view class="gd-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="18px">
        <view class="gd-quota-row">
          <view class="gd-quota"><text class="gd-quota-value">0 / 3</text><text class="gd-quota-label">本月已用次数</text></view>
          <text class="gd-quota-note">家庭管理员与付费决策人可代申请导出</text>
        </view>
        <button class="ss-reset-button gd-primary" @tap="requestExport"><text class="gd-primary-label">申请导出我的数据</text></button>
        <text class="gd-note-inline">导出内容：账号信息、家书消息、设备授权记录；生成加密包后通过站内通知发送。</text>
      </uni-card></view>

      <view class="gd-section-heading"><text>撤销授权</text></view>
      <view class="gd-panel gd-list-panel"><uni-list :border="false">
        <uni-list-item title="停止共享我的数据" note="前往授权中心逐项撤回（仅限本人操作的部分）" :clickable="true" :showArrow="true" @click="go('consent/index')" />
        <uni-list-item title="解除家人对我的可见授权" note="家庭内成员级共享，可随时撤回" :clickable="true" :showArrow="true" @click="go('device/settings', { id: 'sample-bed' })" />
      </uni-list></view>

      <view class="gd-section-heading"><text>账号注销</text><text class="gd-heading-note">与家庭退订分开</text></view>
      <view class="gd-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="18px">
        <view class="gd-note-row"><uni-icons type="info" :size="13" color="#8C704D" /><text>注销账号不等于退订家庭服务：订阅仍在有效期时，注销前需先处理付费与家庭负责人移交。</text></view>
        <view class="gd-note-row"><uni-icons type="info" :size="13" color="#98A198" /><text>注销后账号数据匿名化保留 6 个月用于审计，之后物理删除。</text></view>
        <button class="ss-reset-button gd-danger" @tap="deleteAccount"><text class="gd-danger-label">申请注销账号</text></button>
      </uni-card></view>

      <view class="gd-section-heading"><text>身故申报</text></view>
      <view class="gd-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="18px">
        <view class="gd-note-row"><uni-icons type="info" :size="13" color="#98A198" /><text>监护人或继承人可提交身故证明，处理账号封存与数据处置；流程需人工审核。</text></view>
        <button class="ss-reset-button gd-secondary" @tap="reportDeath"><text class="gd-secondary-label">提交身故申报</text></button>
      </uni-card></view>

      <view class="gd-section-heading"><text>协议文本</text></view>
      <view class="gd-panel gd-list-panel"><uni-list :border="false">
        <uni-list-item title="用户协议与隐私政策" note="当前为 draft-1 测试草稿，正式文本待运营方核实" :clickable="true" :showArrow="true" @click="go('legal/index')" />
      </uni-list></view>
    </view></view>
  </s-layout>
</template>
<script>
  import { goGuard, guardNotice } from '@/sheep/guard/demo';
  export default {
    methods: {
      go: goGuard,
      notice: guardNotice,
      requestExport() {
        uni.showActionSheet({
          itemList: ['仅账号信息', '账号信息 + 家书消息', '全部可导出数据'],
          success: () => guardNotice('导出申请已登记（演示）', '真实环境将进入服务端队列，生成加密包后通过站内通知发送下载链接；每月限 3 次。'),
        });
      },
      deleteAccount() {
        uni.showModal({
          title: '申请注销', content: '注销前请确认：家庭负责人已移交、订阅已处理。注销不可撤销，账号数据将按规则删除。继续？',
          confirmText: '继续', confirmColor: '#B4552D',
          success: ({ confirm }) => { if (confirm) guardNotice('注销申请已登记（演示）', '真实环境将进行身份核验并进入冷静期。'); },
        });
      },
      reportDeath() { guardNotice('身故申报（演示）', '需提交身份关系证明与医学证明，人工审核后处理账号封存与数据处置。'); },
    },
  };
</script>
<style lang="scss">
  @import "@/sheep/guard/styles/page.scss";
  .demo-banner{display:flex;align-items:center;gap:7px;background:#FAF3E7;border:1rpx solid #E8D9BC;border-radius:12px;padding:9px 13px;margin-bottom:12px;}
  .demo-banner text{color:#8C704D;font-size:12px;line-height:18px;}
  .gd-panel{background:#FFFFFF;border:1rpx solid #E3E9E0;border-radius:20px;overflow:hidden;box-shadow:0 3px 14px rgba(35,59,50,.02);margin-bottom:4px;}
  .gd-list-panel{padding:4px 6px;}
  .gd-head{display:flex;align-items:center;gap:13px;}
  .gd-head-icon{width:46px;height:46px;border-radius:14px;background:#EAF1E8;display:flex;align-items:center;justify-content:center;flex-shrink:0;}
  .gd-head-copy{flex:1;min-width:0;}
  .gd-head-title{display:block;font-size:19px;font-weight:600;color:#233B32;line-height:27px;}
  .gd-head-caption{display:block;font-size:12px;color:#6D7D74;margin-top:3px;}
  .gd-section-heading{display:flex;align-items:baseline;justify-content:space-between;padding:20px 3px 12px;font-size:14px;line-height:22px;font-weight:600;color:#536B5B;}
  .gd-heading-note{font-size:11px;color:#98A198;font-weight:400;}
  .gd-quota-row{display:flex;align-items:center;gap:14px;margin-bottom:14px;}
  .gd-quota{background:#F1F5EF;border-radius:12px;padding:12px 16px;text-align:center;flex-shrink:0;}
  .gd-quota-value{display:block;font-size:19px;font-weight:600;color:#233B32;line-height:26px;}
  .gd-quota-label{display:block;font-size:11px;color:#6D7D74;margin-top:2px;}
  .gd-quota-note{flex:1;min-width:0;font-size:12px;color:#6D7D74;line-height:18px;}
  .gd-primary{display:flex;align-items:center;justify-content:center;width:100%;min-height:48px;padding:12px 16px;border:1rpx solid #246A54;border-radius:12px;background:#246A54;color:#FFFFFF;font-size:15px;line-height:22px;}
  .gd-primary-label{font-size:15px;line-height:22px;font-weight:500;}
  .gd-danger{display:flex;align-items:center;justify-content:center;width:100%;min-height:48px;margin-top:14px;padding:12px 16px;border:1rpx solid #E8D4BD;border-radius:12px;background:#FAF3E7;color:#9E6236;font-size:15px;line-height:22px;}
  .gd-danger-label{font-size:15px;line-height:22px;font-weight:500;}
  .gd-secondary{display:flex;align-items:center;justify-content:center;width:100%;min-height:48px;margin-top:14px;padding:12px 16px;border:1rpx solid #D1DFD1;border-radius:12px;background:#FFFFFF;color:#246A54;font-size:15px;line-height:22px;}
  .gd-secondary-label{font-size:15px;line-height:22px;}
  .gd-note-inline{display:block;color:#98A198;font-size:11px;line-height:17px;margin-top:10px;}
  .gd-note-row{display:flex;align-items:flex-start;gap:7px;padding:4px 0;}
  .gd-note-row text{font-size:12px;color:#6D7D74;line-height:19px;}
</style>
