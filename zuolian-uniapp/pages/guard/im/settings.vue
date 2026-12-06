<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}" title="家书设置">
    <view class="guard-page"><view class="g-content">
      <view class="gs-row">
        <view class="gs-copy"><text class="gs-title">接收家书通知</text><text class="gs-desc">家人发来语音家书时提醒你</text></view>
        <switch :checked="notify" color="#246A54" @change="onNotifyChange" />
      </view>
      <view class="gs-row">
        <view class="gs-copy"><text class="gs-title">消息保留时长</text><text class="gs-desc">到期后自动清理历史家书</text></view>
        <picker mode="selector" :range="retentionOptions" :value="retentionIndex" @change="onRetentionChange">
          <view class="gs-picker"><text>{{ retentionOptions[retentionIndex] }}</text><uni-icons type="right" :size="14" color="#B6C2BA" /></view>
        </picker>
      </view>
      <text class="g-note">通知推送与到期自动清理上线后将按以上设置执行；当前设置保存在本机。</text>
    </view></view>
  </s-layout>
</template>
<script setup>
  // 家书设置（2026-11-17 需求 18）：通知开关 + 保留期（PRD FR-C-067 留存 24 个月可配）。
  // guard 域暂无用户级设置存储（后端推送/清理管道未上线），先落本机 uni.setStorageSync，
  // 迁移时由后端接管同名配置。
  import { ref, computed } from 'vue';
  const notify = ref(uni.getStorageSync('guard-im-notify') !== 'off');
  const retentionOptions = ['12 个月', '18 个月', '24 个月', '36 个月'];
  const RETENTION_MONTHS = [12, 18, 24, 36];
  const retentionMonths = ref(Number(uni.getStorageSync('guard-im-retention-months')) || 24);
  const retentionIndex = computed(() => {
    const index = RETENTION_MONTHS.indexOf(retentionMonths.value);
    return index < 0 ? 2 : index;
  });
  function onNotifyChange(event) {
    notify.value = !!(event?.detail?.checked);
    uni.setStorageSync('guard-im-notify', notify.value ? 'on' : 'off');
    uni.showToast({ title: notify.value ? '已开启通知' : '已关闭通知', icon: 'none' });
  }
  function onRetentionChange(event) {
    const index = Number(event?.detail?.value);
    if (Number.isNaN(index) || index < 0 || index >= RETENTION_MONTHS.length) return;
    retentionMonths.value = RETENTION_MONTHS[index];
    uni.setStorageSync('guard-im-retention-months', retentionMonths.value);
    uni.showToast({ title: '保留 ' + retentionOptions[index], icon: 'none' });
  }
</script>
<style lang="scss">
  @import "@/sheep/guard/styles/page.scss";
  .gs-row{display:flex;align-items:center;justify-content:space-between;gap:12px;background:#FFFFFF;border:1rpx solid #E3E9E0;border-radius:14px;padding:14px;margin-bottom:10px;}
  .gs-copy{flex:1;min-width:0;}
  .gs-title{display:block;font-size:15px;font-weight:600;color:#233B32;}
  .gs-desc{display:block;margin-top:4px;font-size:12px;color:#7A8980;}
  .gs-picker{display:flex;align-items:center;gap:4px;min-height:44px;color:#246A54;font-size:14px;}
</style>
