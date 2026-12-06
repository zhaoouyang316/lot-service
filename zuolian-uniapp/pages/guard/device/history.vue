<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" :guardShowMenu="false" navbar="normal"
    color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{ color: '#F6F7F3' }" title="检测记录">
    <view class="guard-page">
      <view class="history-content">
        <view v-if="device" class="history-device-card">
          <uni-card margin="0" spacing="0" padding="0" :is-shadow="false" :border="false">
            <view class="history-device">
              <view class="history-device-icon">
                <uni-icons type="scan" :size="23" color="#246A54" />
              </view>
              <view class="history-device-copy">
                <text class="history-device-name">{{ device.name }}</text>
                <text class="history-device-subtitle">{{ device.subject }}{{ apiMode ? '' : ' · 记录预览' }}</text>
              </view>
            </view>
          </uni-card>
        </view>

        <uni-load-more v-if="loading && !records.length" status="loading"
          :content-text="{ contentrefresh: '正在读取检测记录' }" />
        <view v-else-if="error || !records.length" class="history-empty">
          <uni-icons :type="error ? 'info' : 'calendar'" :size="30" color="#527360" />
          <text class="history-empty-title">{{ error ? '检测记录读取失败' : '还没有检测记录' }}</text>
          <text v-if="error" class="history-device-subtitle">{{ error }}</text>
          <button v-if="error" class="ss-reset-button g-secondary history-retry" @tap="load">重新加载</button>
        </view>

        <template v-else>
          <view v-for="group in recordGroups" :key="group.date" class="history-group">
            <text class="history-date">{{ group.date }}</text>
            <view class="history-list">
              <uni-list :border="false">
                <uni-list-item v-for="item in group.items" :key="item.sessionId || item.time"
                  :title="item.time" clickable show-arrow @click="open(item)">
                  <template #footer>
                  <view class="history-status">
                    <uni-tag text="查看报告" custom-style="background-color:#E5F1E8;color:#246A54;border-color:#E5F1E8;" size="small" circle />
                    </view>
                  </template>
                </uni-list-item>
              </uni-list>
            </view>
          </view>
        </template>
      </view>
    </view>
  </s-layout>
</template>

<script>
  import { findDevice, goGuard } from '@/sheep/guard/demo';
  import { deviceApiEnabled, DeviceApi, mapDevice } from '@/sheep/guard/devices';

  export default {
    data() {
      return {
        device: null,
        deviceId: '',
        apiMode: deviceApiEnabled,
        error: '',
        loading: false,
        records: deviceApiEnabled ? [] : [
          { date: '2026年11月3日', time: '09:41' },
        ],
      };
    },
    computed: {
      recordGroups() {
        const groups = new Map();
        for (const item of this.records) {
          if (!groups.has(item.date)) groups.set(item.date, []);
          groups.get(item.date).push(item);
        }
        return Array.from(groups, ([date, items]) => ({ date, items }));
      },
    },
    onLoad(query) {
      this.deviceId = query.id;
      if (!this.apiMode) this.device = findDevice(query.id);
    },
    onShow() {
      if (this.apiMode) this.load();
    },
    methods: {
      async load() {
        if (this.loading) return;
        this.loading = true;
        this.error = '';
        try {
          const [device, rows] = await Promise.all([
            DeviceApi.get(this.deviceId),
            DeviceApi.history(this.deviceId, 1, 20, true),
          ]);
          this.device = mapDevice(device);
          this.records = rows.filter((row) => row.reportStatus === 'REPORT_READY').map((row) => {
            const date = new Date(Number(row.createdAt));
            const hasTime = Boolean(row.createdAt) && !Number.isNaN(date.getTime());
            return {
              sessionId: row.sessionId,
              date: hasTime ? `${date.getFullYear()}年${date.getMonth() + 1}月${date.getDate()}日` : '日期未知',
              time: hasTime ? `${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}` : '时间未知',
            };
          });
        } catch (error) {
          this.device = null;
          this.records = [];
          this.error = error?.message || '读取失败';
        } finally {
          this.loading = false;
        }
      },
      open(item) {
        if (this.apiMode) {
          goGuard('device/report', { id: this.deviceId, sessionId: item.sessionId });
        } else if (this.device) {
          goGuard('device/report', { id: this.device.id, mode: 'preview' });
        }
      },
    },
  };
</script>

<style lang="scss">
  @import '@/sheep/guard/styles/page.scss';

  .history-content { max-width: 480px; margin: 0 auto; padding: 12px 16px 32px; padding-bottom: calc(32px + env(safe-area-inset-bottom)); }
  .history-device-card { overflow: hidden; border: 1rpx solid #D8E6DA; border-radius: 16px; }
  .history-device { display: flex; align-items: center; padding: 15px 16px; background: #E8F1E8; }
  .history-device-icon { display: flex; flex-shrink: 0; align-items: center; justify-content: center; width: 42px; height: 42px; border-radius: 12px; background: #FAFCF8; }
  .history-device-copy { min-width: 0; margin-left: 11px; }
  .history-device-name { display: block; overflow: hidden; color: #233B32; font-size: 17px; font-weight: 700; text-overflow: ellipsis; white-space: nowrap; }
  .history-device-subtitle { display: block; margin-top: 2px; color: #4F675A; font-size: 13px; }
  .history-group { margin-top: 19px; }
  .history-date { display: block; margin: 0 4px 7px; color: #4F675A; font-size: 13px; font-weight: 600; }
  .history-list { overflow: hidden; border: 1rpx solid #E0E8DF; border-radius: 14px; background: #FFF; }
  .history-status { display: flex; flex-shrink: 0; align-items: center; margin-left: 8px; }
  .history-empty { padding: 34px 16px; text-align: center; }
  .history-empty-title { display: block; margin: 8px 0 4px; color: #233B32; font-size: 16px; font-weight: 600; }
  .history-retry { width: 136px; color: #246A54; }
</style>
