<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}" title="通话记录">
    <view class="voip-records">
      <view class="filter-tabs">
        <button class="ss-reset-button filter-tab" :class="{ active: filter === 'all' }" @tap="switchFilter('all')">全部</button>
        <button class="ss-reset-button filter-tab" :class="{ active: filter === 'missed' }" @tap="switchFilter('missed')">
          未接<text v-if="missedCount > 0" class="missed-dot">{{ missedCount > 99 ? '99+' : missedCount }}</text>
        </button>
      </view>

      <view v-if="!loading && records.length === 0" class="empty">
        <text>{{ filter === 'missed' ? '没有未接来电' : '暂无通话记录，去守护首页呼叫家人吧' }}</text>
      </view>

      <view v-for="row in records" :key="row.callId" class="record-card" @tap="callAgain(row)">
        <view class="record-icon" :class="row.direction === 1 ? 'out' : 'in'">
          <text>{{ row.direction === 1 ? '↗' : '↙' }}</text>
        </view>
        <view class="record-main">
          <view class="record-name-row">
            <text class="record-name">{{ row.name || '守护家人' }}</text>
            <text class="record-status" :class="statusClass(row.status)">{{ statusText(row.status) }}</text>
          </view>
          <text class="record-time">{{ formatTime(row.startTime) }}<template v-if="durationText(row)"> · {{ durationText(row) }}</template></text>
        </view>
        <view class="record-again">呼叫</view>
      </view>

      <view v-if="loading" class="loading"><text>加载中…</text></view>
      <view v-else-if="hasMore && records.length > 0" class="load-more" @tap="loadMore"><text>加载更多</text></view>
    </view>
  </s-layout>
</template>

<script setup>
  // 2026-11-23 微信硬件 VOIP · 通话记录页（04 交互设计 §4）。
  // 全部/未接两个 tab；卡片点击弹确认走「再次呼叫」（call.vue 全流程）；hubDeviceId+sn 来自
  // device/list 按 hub 匹配（记录行带 hubDeviceId；sn 呼叫插件需要，设备未注册时无 sn 则提示）。
  import { onShow } from '@dcloudio/uni-app';
  import { computed, ref } from 'vue';
  import $store from '@/sheep/store';
  import VoipApi from '@/sheep/api/guard/voip';

  const records = ref([]);
  const filter = ref('all'); // all | missed
  const loading = ref(false);
  const page = ref(1);
  const total = ref(0);
  const missedCount = ref(0);
  const hubMap = ref({}); // hubDeviceId → {sn, name}
  const PAGE_SIZE = 20;

  const hasMore = computed(() => records.value.length < (filter.value === 'all' ? total.value : missedCount.value));

  function toast(title) { uni.showToast({ icon: 'none', title }); }

  function statusText(status) {
    return ({
      10: '呼叫中', 20: '已接通', 30: '已结束', 40: '未接听', 50: '已拒绝', 60: '已取消',
    })[status] || '通话';
  }
  function statusClass(status) {
    if (status === 40) return 'missed';
    if (status === 20) return 'connected';
    if (status === 30) return 'ended';
    return 'muted';
  }
  function durationText(row) {
    if (row.connectTime && row.endTime) {
      const seconds = Math.max(1, Math.round((row.endTime - row.connectTime) / 1000));
      return `${Math.floor(seconds / 60)}分${seconds % 60}秒`;
    }
    return '';
  }
  function formatTime(value) {
    if (!value) return '';
    const date = new Date(Number(value));
    if (Number.isNaN(date.getTime())) return '';
    const hm = `${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`;
    const now = new Date();
    if (date.toDateString() === now.toDateString()) return hm;
    const yesterday = new Date(now); yesterday.setDate(yesterday.getDate() - 1);
    if (date.toDateString() === yesterday.toDateString()) return `昨天 ${hm}`;
    return `${date.getMonth() + 1}月${date.getDate()}日 ${hm}`;
  }

  async function loadHubs() {
    try {
      const list = await VoipApi.deviceList();
      const map = {};
      (list || []).forEach((row) => { if (row.hubDeviceId) map[String(row.hubDeviceId)] = row; });
      hubMap.value = map;
    } catch (e) { /* 静默：hub 信息缺失只影响再次呼叫的 sn */ }
  }

  async function load(reset) {
    if (!reset && !hasMore.value) return;
    if (reset) { page.value = 1; records.value = []; }
    loading.value = true;
    try {
      const status = filter.value === 'missed' ? 40 : undefined;
      const data = await VoipApi.callPage(reset ? 1 : page.value + 1, PAGE_SIZE, status);
      const list = (data?.list || []).map((row) => {
        const hub = hubMap.value[String(row.hubDeviceId)];
        return { ...row, name: hub?.name || row.hubDeviceId, sn: hub?.sn };
      });
      records.value = reset ? list : records.value.concat(list);
      page.value = reset ? 1 : page.value + 1;
      total.value = Number(data?.total) || 0;
      if (filter.value === 'all') {
        const missed = await VoipApi.callPage(1, 1, 40).catch(() => null);
        missedCount.value = Number(missed?.total) || 0;
      }
    } catch (e) {
      toast(e?.message || '通话记录加载失败');
    } finally {
      loading.value = false;
    }
  }

  function switchFilter(next) {
    if (filter.value === next) return;
    filter.value = next;
    load(true);
  }
  function loadMore() { load(false); }

  function callAgain(row) {
    const hub = hubMap.value[String(row.hubDeviceId)];
    if (!hub || !hub.sn || !hub.registered) { toast('设备暂未开通通话'); return; }
    uni.navigateTo({
      url: `/pages/guard/voip/call?hubDeviceId=${row.hubDeviceId}&sn=${hub.sn}&peerName=${encodeURIComponent(hub.name || '')}`,
    });
  }

  onShow(() => {
    if (!$store('user')?.isLogin) { records.value = []; missedCount.value = 0; return; }
    loadHubs().then(() => load(true));
  });
</script>

<style scoped lang="scss">
  .voip-records { padding: 24rpx 32rpx 60rpx; }
  .filter-tabs { display: flex; gap: 20rpx; margin-bottom: 24rpx; }
  .filter-tab {
    position: relative; height: 64rpx; padding: 0 36rpx; border-radius: 32rpx;
    background: #FFFFFF; color: #6D7D74; font-size: 26rpx;
    display: flex; align-items: center;
    &.active { background: #246A54; color: #FFFFFF; }
  }
  .missed-dot {
    margin-left: 10rpx; min-width: 32rpx; height: 32rpx; padding: 0 8rpx; border-radius: 16rpx;
    background: #E25B4A; color: #FFFFFF; font-size: 20rpx;
    display: flex; align-items: center; justify-content: center;
  }
  .record-card {
    display: flex; align-items: center; background: #FFFFFF; border-radius: 24rpx;
    padding: 28rpx 28rpx; margin-bottom: 20rpx;
  }
  .record-icon {
    width: 84rpx; height: 84rpx; border-radius: 50%; font-size: 36rpx;
    display: flex; align-items: center; justify-content: center;
    &.out { background: #EAF1ED; color: #246A54; }
    &.in { background: #F3EEE6; color: #8A7355; }
  }
  .record-main { flex: 1; margin-left: 24rpx; overflow: hidden; }
  .record-name-row { display: flex; align-items: center; justify-content: space-between; }
  .record-name { font-size: 30rpx; color: #233B32; font-weight: 600; }
  .record-status { font-size: 24rpx; &.missed { color: #E25B4A; } &.connected { color: #246A54; } &.ended, &.muted { color: #6D7D74; } }
  .record-time { display: block; margin-top: 8rpx; font-size: 24rpx; color: #6D7D74; }
  .record-again { color: #246A54; font-size: 26rpx; padding: 12rpx 24rpx; }
  .empty, .loading, .load-more { text-align: center; color: #6D7D74; font-size: 26rpx; padding: 80rpx 0; }
</style>
