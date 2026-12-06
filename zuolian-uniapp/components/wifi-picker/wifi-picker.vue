<template>
  <view class="wp-root">
    <button v-if="canScan" class="wp-btn" :class="{ 'wp-btn-inline': inline }"
      :disabled="scanning || disabled" @tap="scan">
      <uni-icons v-if="inline && !scanning" type="search" size="16" color="#246A54" />
      <text>{{ scanning ? '扫描中' : inline ? '选网络' : '扫描' }}</text>
    </button>

    <!-- WiFi 列表弹层 -->
    <view v-if="visible" class="wp-popup">
      <view class="wp-mask" @tap="close" />
      <view class="wp-content">
        <view class="wp-header">
          <view>
            <text class="wp-title">附近的 2.4G WiFi</text>
            <text class="wp-sub">当前网络优先，频段未知时请确认是 2.4 GHz</text>
          </view>
          <text class="wp-close" @tap="close">✕</text>
        </view>
        <scroll-view scroll-y class="wp-list">
          <view v-for="item in displayedNetworks" :key="item.SSID" class="wp-item" @tap="pick(item)">
            <view class="wp-info">
              <text class="wp-ssid">{{ item.SSID }}</text>
              <text v-if="item.isCurrent" class="wp-band">当前连接{{ item.frequency ? '' : ' · 频段未知' }}</text>
              <text v-else-if="item.frequency" class="wp-band">{{ item.frequency }} MHz</text>
            </view>
            <view v-if="item.signalStrength != null && item.signalStrength !== ''" class="wp-signal"
              role="img" :aria-label="signalLabel(item.signalStrength)">
              <view v-for="bar in 4" :key="bar" class="wp-signal-bar"
                :class="{ 'wp-signal-bar-active': bar <= signalBars(item.signalStrength) }" />
            </view>
          </view>
          <view v-if="scanning || !displayedNetworks.length" class="wp-empty">
            {{ statusText }}
          </view>
        </scroll-view>
      </view>
    </view>
  </view>
</template>

<script>
  function supportsProvisioningBand(frequency) {
    const mhz = Number(frequency) || 0;
    return mhz === 0 || (mhz >= 2400 && mhz <= 2500);
  }

  /**
   * wifi-picker 周边 WiFi 扫描选择组件（全局复用，easycom 自动注册）
   *
   * current 供父页面首次预填，select 表示用户主动选择。
   *
   * Android 扫描前走项目已有的位置授权流程。微信 iOS 由系统无线局域网设置扫描。
   */
  export default {
    name: 'wifi-picker',
    props: {
      disabled: { type: Boolean, default: false },
      inline: { type: Boolean, default: false },
    },
    data() {
      return {
        canScan: false,
        isIos: false,
        scanning: false,
        visible: false,
        list: [],
        currentNetwork: null,
        statusText: '',
        scanAttempt: 0,
      };
    },
    computed: {
      displayedNetworks() {
        const byName = new Map();
        for (const network of this.list) {
          if (!byName.has(network.SSID)) byName.set(network.SSID, network);
        }
        const current = this.currentNetwork;
        if (!current) return [...byName.values()];
        const scanned = byName.get(current.SSID);
        byName.delete(current.SSID);
        return [{
          ...current,
          frequency: current.frequency || scanned?.frequency,
          signalStrength: scanned?.signalStrength ?? current.signalStrength,
          isCurrent: true,
        }, ...byName.values()];
      },
    },
    created() {
      const api = (typeof wx !== 'undefined') ? wx : uni;
      const platform = uni.getSystemInfoSync().platform;
      this.isIos = platform === 'ios' && typeof wx !== 'undefined';
      this.canScan = (platform === 'android' || this.isIos)
        && [api.startWifi, api.getWifiList, api.onGetWifiList].every((fn) => typeof fn === 'function');
      if (!this.canScan) return;
      this._onWifiList = (res) => {
        if (this._awaitingIosList) {
          this._awaitingIosList = false;
          // 本组件只回填名称，空列表让 iOS 结束系统交互。
          if (typeof api.setWifiList === 'function') api.setWifiList({ wifiList: [], fail: () => {} });
        }
        if (this.scanning && this._waitingForList) this.handleList(res && res.wifiList);
      };
      api.onGetWifiList(this._onWifiList);
      this.ensureWifi(api).then(() => this.refreshCurrentNetwork(api)).catch(() => {});
    },
    beforeUnmount() {
      this._wifiDisposed = true;
      this.close();
      const api = (typeof wx !== 'undefined') ? wx : uni;
      if (this._onWifiList && typeof api.offGetWifiList === 'function') api.offGetWifiList(this._onWifiList);
    },
    methods: {
      ensureWifi(api) {
        if (!this._wifiInitialization) {
          this._wifiInitialization = new Promise((resolve, reject) => {
            api.startWifi({ success: resolve, fail: reject });
          }).catch((error) => {
            this._wifiInitialization = null;
            throw error;
          });
        }
        return this._wifiInitialization;
      },
      refreshCurrentNetwork(api) {
        if (this._wifiDisposed || typeof api.getConnectedWifi !== 'function') return;
        const request = (this._currentWifiRequest || 0) + 1;
        this._currentWifiRequest = request;
        api.getConnectedWifi({
          success: ({ wifi }) => {
            if (this._wifiDisposed || this._currentWifiRequest !== request) return;
            this.currentNetwork = wifi?.SSID && supportsProvisioningBand(wifi.frequency) ? wifi : null;
            if (this.currentNetwork && !this._currentEmitted) {
              this._currentEmitted = true;
              this.$emit('current', this.currentNetwork);
            }
          },
          fail: () => {},
        });
      },
      scan() {
        if (!this.canScan || this.scanning || this.disabled) return;
        if (this.isIos) {
          uni.showModal({
            title: '在 iPhone 上查找网络',
            content: '系统会先打开「设置 → 微信」。请返回设置首页，点「无线局域网」。等附近网络出现后，再切回小程序选择。',
            confirmText: '打开设置',
            cancelText: '手动输入',
            success: (res) => { if (res.confirm) this.startScan(); },
          });
          return;
        }
        this.startScan();
      },
      startScan() {
        this.visible = true;
        this.scanning = true;
        this.list = [];
        this.statusText = this.isIos
          ? '从「设置 → 微信」返回设置首页，进入「无线局域网」后再切回这里。'
          : '正在扫描…';
        const attempt = ++this.scanAttempt;
        const isCurrent = () => this.scanning && this.scanAttempt === attempt;
        const api = (typeof wx !== 'undefined') ? wx : uni;
        const fail = (title, error) => {
          if (!isCurrent()) return;
          this.finishScan();
          const message = (error && (error.errMsg || error.message)) || '未知错误';
          this.statusText = '扫描失败，可关闭后手动输入 Wi‑Fi 名称。';
          uni.showModal({ title, content: message, showCancel: false });
        };
        const requestList = () => {
          if (!isCurrent()) return;
          this.refreshCurrentNetwork(api);
          this._waitingForList = true;
          this._awaitingIosList = this.isIos;
          this._scanTimeout = setTimeout(() => {
            if (!isCurrent()) return;
            this.finishScan();
            this.statusText = '未收到 Wi‑Fi 列表，可重新扫描或手动输入名称。';
          }, this.isIos ? 60000 : 15000);
          api.getWifiList({
            fail: (error) => {
              if (this.scanAttempt === attempt) this._awaitingIosList = false;
              fail('WiFi 扫描失败', error);
            },
          });
        };
        this.ensureWifi(api).then(() => {
          if (!isCurrent()) return;
          if (this.isIos) {
            requestList();
            return;
          }
          api.getLocation({
            type: 'wgs84',
            success: requestList,
            fail: (error) => fail('无法获取位置，请检查定位权限', error),
          });
        }).catch((error) => fail('启动 WiFi 失败', error));
      },
      handleList(all) {
        this.list = (all || [])
          .filter((item) => item.SSID && supportsProvisioningBand(item.frequency))
          .sort((a, b) => Number(b.signalStrength) - Number(a.signalStrength));
        this.finishScan();
        this.statusText = '未发现可选网络，可手动输入 2.4 GHz Wi‑Fi 名称。';
      },
      pick(item) {
        if (!supportsProvisioningBand(item.frequency)) {
          uni.showToast({ title: '请选择 2.4 GHz 网络', icon: 'none' });
          return;
        }
        this.$emit('select', {
          SSID: item.SSID,
          frequency: item.frequency,
          signalStrength: item.signalStrength,
        });
        this.close();
      },
      finishScan() {
        clearTimeout(this._scanTimeout);
        this._scanTimeout = null;
        this._waitingForList = false;
        this.scanning = false;
      },
      close() {
        this.finishScan();
        this.visible = false;
      },
      signalBars(value) {
        const strength = Number(value);
        if (!Number.isFinite(strength) || strength <= 0) return 0;
        const fraction = this.isIos ? strength : strength / 100;
        return Math.min(4, Math.ceil(fraction * 4));
      },
      signalLabel(value) {
        return ['信号很弱', '信号弱', '信号一般', '信号良好', '信号强'][this.signalBars(value)];
      },
    },
  };
</script>

<style lang="scss" scoped>
  .wp-root { display: flex; }

  /* 2026-12-01 随行拉伸：在 align-items: stretch 的输入行里高度自动与输入框对齐 */
  .wp-btn {
    display: flex;
    align-items: center;
    justify-content: center;
    width: 132rpx;
    margin: 0 0 0 16rpx;
    padding: 0 16rpx;
    border: 1px solid #246A54;
    border-radius: 12px;
    background: #E8F0E9;
    color: #246A54;
    font-size: 13px;
    font-weight: 700;
    &::after { border: none; }
  }

  .wp-btn.wp-btn-inline {
    width: auto;
    min-height: 44px;
    gap: 4px;
    margin: auto 0;
    padding: 0 9px;
    border: 0;
    border-left: 1rpx solid #D6E2D8;
    border-radius: 0;
    background: transparent;
    white-space: nowrap;
    line-height: 1.4;
  }

  .wp-popup { position: fixed; left: 0; right: 0; top: 0; bottom: 0; z-index: 999; display: flex; align-items: flex-end; }
  .wp-mask { position: absolute; left: 0; right: 0; top: 0; bottom: 0; background: rgba(0, 0, 0, .45); }
  .wp-content { position: relative; width: 100%; max-height: 65vh; padding: 16px 16px calc(16px + env(safe-area-inset-bottom)); border-radius: 18px 18px 0 0; background: #FFF; box-sizing: border-box; display: flex; flex-direction: column; }
  .wp-header { display: flex; align-items: flex-start; justify-content: space-between; margin-bottom: 10px; }
  .wp-title { display: block; color: #233B32; font-size: 16px; font-weight: 700; }
  .wp-sub { display: block; margin-top: 2px; color: #81958A; font-size: 12px; }
  .wp-close { padding: 4px 10px; color: #81958A; font-size: 18px; }
  .wp-list { max-height: 52vh; border-radius: 12px; background: #F4F7F2; }
  .wp-item { display: flex; align-items: center; justify-content: space-between; width: 100%; padding: 12px; box-sizing: border-box; border-bottom: 1rpx solid #E6EEE6; }
  .wp-item:last-child { border-bottom: none; }
  .wp-info { flex: 1; min-width: 0; display: flex; flex-direction: column; }
  .wp-ssid { color: #233B32; font-size: 15px; font-weight: 500; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .wp-band { margin-top: 2px; color: #81958A; font-size: 11px; }
  .wp-signal { display: flex; flex-shrink: 0; align-items: flex-end; margin-left: 12px; }
  .wp-signal-bar { width: 4px; margin-left: 2px; border-radius: 1px; background: #D1DDD3; }
  .wp-signal-bar:nth-child(1) { height: 5px; margin-left: 0; }
  .wp-signal-bar:nth-child(2) { height: 8px; }
  .wp-signal-bar:nth-child(3) { height: 11px; }
  .wp-signal-bar:nth-child(4) { height: 14px; }
  .wp-signal-bar-active { background: #246A54; }
  .wp-empty { padding: 30px 12px; text-align: center; color: #52695D; font-size: 13px; }
</style>
