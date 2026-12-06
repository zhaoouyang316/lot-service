<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{ color: '#F6F7F3' }" title="跌倒告警记录">
    <view class="guard-page">
      <view class="gfa-content">
        <view class="gfa-hint"><uni-icons type="info" :size="14" color="#7A8980" /><text>云帆跌倒雷达检测到跌倒时的记录；点击条目标记已读。</text></view>

        <view v-if="loading && !rows.length" class="gfa-empty">正在读取告警记录…</view>
        <view v-else-if="error && !rows.length" class="gfa-empty">
          <text>{{ error }}</text>
          <button class="ss-reset-button gfa-retry" @tap="reload">重新加载</button>
        </view>
        <view v-else-if="!rows.length" class="gfa-empty">暂无跌倒告警记录</view>

        <template v-else>
          <view v-for="row in rows" :key="row.id" class="gfa-card" :class="{ 'gfa-card-unread': row.readStatus !== 1 }" @tap="markRead(row)">
            <view class="gfa-card-heading">
              <view class="gfa-badge" :class="'gfa-badge-' + alertClass(row.alertType)">{{ alertTypeText(row.alertType) }}</view>
              <text class="gfa-time">{{ formatTime(row.receivedAt) }}</text>
              <view v-if="row.readStatus !== 1" class="gfa-unread-dot" />
              <text v-else class="gfa-read">已读</text>
            </view>
            <view class="gfa-card-body">
              <text class="gfa-line">设备：{{ row.imei || row.deviceId }}</text>
              <text v-if="row.alarm && row.alarm.fallPosition" class="gfa-line">位置：x={{ row.alarm.fallPosition.x }}, y={{ row.alarm.fallPosition.y }}</text>
              <text class="gfa-line gfa-sub">上报 {{ formatTime(row.receivedAt) }} · {{ notifyText(row.notifyStatus) }}</text>
            </view>
          </view>
          <button v-if="hasMore" class="ss-reset-button gfa-more" :disabled="loading" @tap="loadMore">{{ loading ? '正在加载…' : '加载更多' }}</button>
          <view v-else class="gfa-end">没有更多了</view>
        </template>
      </view>
    </view>
  </s-layout>
</template>
<script>
  import AlertApi from '@/sheep/api/guard/alert';

  // 跌倒告警记录（设计 03 §4，2026-11-24 拍板一期上）：guard_fall_alert 会员侧分页；
  // 只读列表 + 点击标记已读（mark-read 幂等，后端 owner-scoped）。
  export default {
    data() {
      return { rows: [], total: 0, pageNo: 1, pageSize: 20, loading: false, error: '' };
    },
    computed: {
      hasMore() { return this.rows.length < Number(this.total) || 0; },
    },
    onShow() { this.reload(); },
    methods: {
      pad2(n) { return n < 10 ? '0' + n : '' + n; },
      formatTime(value) {
        if (!value) return '—';
        const date = new Date(Number(value));
        if (Number.isNaN(date.getTime())) return '—';
        return `${date.getMonth() + 1}/${date.getDate()} ${this.pad2(date.getHours())}:${this.pad2(date.getMinutes())}`;
      },
      notifyText(status) {
        if (status === 'PUSHED') return '已推送';
        if (status === 'FAILED') return '推送失败';
        if (status === 'NO_SUBSCRIBER') return '未订阅推送';
        return '待推送';
      },
      // 2026-11-24 三源泛化：跌倒/心跳异常/语音呼救（存量行无 alertType 默认 FALL）
      alertTypeText(type) {
        if (type === 'HEARTBEAT') return '心跳异常';
        if (type === 'HELP') return '语音呼救';
        return '跌倒';
      },
      alertClass(type) {
        return type === 'HEARTBEAT' ? 'heartbeat' : (type === 'HELP' ? 'help' : 'fall');
      },
      async reload() {
        this.pageNo = 1;
        this.rows = [];
        this.total = 0;
        await this.fetch();
      },
      async loadMore() {
        if (this.loading || !this.hasMore) return;
        this.pageNo += 1;
        await this.fetch();
      },
      async fetch() {
        if (this.loading) return;
        this.loading = true;
        this.error = '';
        try {
          const data = await AlertApi.page(this.pageNo, this.pageSize);
          const list = data?.list || [];
          this.rows = this.pageNo === 1 ? list : this.rows.concat(list);
          this.total = Number(data?.total) || 0;
        } catch (error) {
          this.error = error?.message || '告警记录读取失败';
        } finally {
          this.loading = false;
        }
      },
      async markRead(row) {
        if (row.readStatus === 1) return;
        try {
          await AlertApi.markRead(row.id);
          row.readStatus = 1;
          this.rows = [...this.rows];
        } catch (error) {
          uni.showToast({ title: error?.message || '标记失败', icon: 'none' });
        }
      },
    },
  };
</script>
<style lang="scss">
  @import "@/sheep/guard/styles/page.scss";
  .gfa-content { padding: 12px 16px calc(32px + env(safe-area-inset-bottom)); }
  .gfa-hint { display: flex; align-items: center; gap: 5px; color: #7A8980; font-size: 12px; line-height: 20px; margin-bottom: 12px; }
  .gfa-empty { padding: 48px 16px; text-align: center; color: #7A8980; font-size: 14px; }
  .gfa-retry { margin-top: 12px; padding: 8px 20px; border-radius: 10px; background: #E8F1E5; color: #246A54; font-size: 14px; }
  .gfa-card { background: #FFFFFF; border: 1rpx solid #E3E9E0; border-radius: 16px; padding: 14px 16px; margin-bottom: 10px; }
  .gfa-card-unread { border-color: #E4C4BC; }
  .gfa-card-heading { display: flex; align-items: center; gap: 8px; }
  .gfa-badge { padding: 2px 9px; border-radius: 6px; background: #FDECEA; color: #B03A2E; font-size: 12px; line-height: 18px; font-weight: 600; }
  .gfa-badge-heartbeat { background: #FBF2E4; color: #B07A2E; }
  .gfa-time { flex: 1; min-width: 0; color: #233B32; font-size: 14px; line-height: 22px; font-weight: 600; }
  .gfa-unread-dot { width: 6px; height: 6px; border-radius: 50%; background: #B03A2E; }
  .gfa-read { color: #9AA49C; font-size: 11px; line-height: 18px; }
  .gfa-card-body { margin-top: 9px; padding-top: 9px; border-top: 1rpx solid #EFF2ED; }
  .gfa-line { display: block; color: #3D5446; font-size: 13px; line-height: 21px; }
  .gfa-sub { color: #8B9890; font-size: 12px; margin-top: 3px; }
  .gfa-more { display: block; margin: 6px auto; padding: 9px 24px; border-radius: 10px; background: #E8F1E5; color: #246A54; font-size: 14px; }
  .gfa-end { text-align: center; color: #9AA49C; font-size: 12px; padding: 10px 0 4px; }
</style>
