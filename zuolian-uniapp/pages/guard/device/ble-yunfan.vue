<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" :guardShowMenu="false" navbar="normal"
    color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{ color: '#F6F7F3' }" :title="mode === 'replace' ? '更换 Wi-Fi' : '添加云帆雷达'">
    <view class="guard-page ga-page">
      <view class="ga-content">
        <view class="ga-progress">
          <view v-for="(label, index) in steps" :key="label" class="ga-progress-item"
            :class="{ 'ga-progress-current': stepIndex === index, 'ga-progress-done': stepIndex > index }">
            <view class="ga-progress-mark">
              <uni-icons v-if="stepIndex > index" type="checkmarkempty" size="13" color="#246A54" />
              <text v-else>{{ index + 1 }}</text>
            </view>
            <text class="ga-progress-label">{{ label }}</text>
          </view>
        </view>

        <view v-if="phase === 'scan'" class="ga-scan">
          <view class="ga-scan-hero">
            <view class="ga-scan-copy">
              <text class="ga-eyebrow">{{ deviceName || '云帆跌倒雷达' }}</text>
              <text class="ga-page-title">连接设备蓝牙</text>
              <text class="ga-scan-id" v-if="serialNo">设备编号 {{ serialNo }}</text>
            </view>
            <view class="ga-radar-stage" aria-hidden="true">
              <view class="ga-radar">
                <view class="ga-radar-led" />
                <view class="ga-radar-key" />
                <view class="ga-radar-sensor" />
              </view>
            </view>
          </view>

          <view class="ga-guide">
            <view class="ga-guide-icon"><uni-icons type="info" size="20" color="#246A54" /></view>
            <view>
              <text class="ga-guide-title">让设备进入配网模式</text>
              <text class="ga-guide-text">长按设备按键约 5 秒，红色指示灯闪烁后松手。</text>
            </view>
          </view>

          <view v-if="sortedDevices.length" class="ga-surface ga-found">
            <view class="ga-found-heading">
              <text class="ga-section-title">附近的设备</text>
              <text class="ga-count">{{ sortedDevices.length }} 台</text>
            </view>
            <view v-for="item in sortedDevices" :key="item.deviceId" class="ga-device-wrap">
              <button class="ss-reset-button ga-device-item"
                :class="{ 'ga-device-selected': connecting && item.deviceId === connectingDeviceId }"
                :disabled="connecting" @tap="pickDevice(item)">
                <view class="ga-list-icon"><uni-icons type="link" size="20" color="#246A54" /></view>
                <view class="ga-device-info">
                  <text class="ga-device-name">云帆跌倒雷达</text>
                  <text class="ga-device-mac">{{ shortId(item.deviceId) }}</text>
                </view>
                <text class="ga-device-signal">{{ connecting && item.deviceId === connectingDeviceId ? '连接中…' : signalLabel(item.rssi) }}</text>
                <uni-icons type="right" size="15" color="#5C7467" />
              </button>
            </view>
          </view>
          <view v-else-if="scanning || searchFinished" class="ga-scan-status">
            <text class="ga-scan-status-title">{{ scanning ? '正在搜索附近的雷达' : '暂未找到雷达' }}</text>
            <text class="ga-guide-text">{{ scanning ? '请让手机靠近设备，并保持指示灯闪烁。' : '确认手机蓝牙已开启、雷达红灯正在闪烁，再试一次。' }}</text>
          </view>
          <button class="ss-reset-button ga-search"
            hover-class="ga-search-pressed" :disabled="connecting || startingScan" @tap="toggleScan">
            <uni-icons v-if="!startingScan && !connecting" :type="scanning ? 'closeempty' : 'search'" size="20" color="#246A54" />
            <text>{{ scanButtonText }}</text>
          </button>
        </view>

        <view v-else-if="phase === 'form'" class="ga-network">
          <view class="ga-section-head">
            <text class="ga-page-title">{{ mode === 'replace' ? '选择新网络' : '连接 Wi-Fi' }}</text>
            <text class="ga-guide-text">{{ mode === 'replace' ? '选择雷达要连接的 2.4 GHz 网络。' : '选择家庭的 2.4 GHz 网络，让雷达保持在线。' }}</text>
          </view>
          <view class="ga-device-strip">
            <view class="ga-list-icon"><uni-icons type="link" size="19" color="#246A54" /></view>
            <view class="ga-device-info">
              <text class="ga-device-name">{{ deviceName || '云帆跌倒雷达' }}</text>
              <text class="ga-strip-status" :class="{ 'ga-meta-warn': connectionLost }">{{ connected ? '蓝牙已连接' : '蓝牙已断开' }}</text>
            </view>
            <button class="ss-reset-button ga-step-switch" :disabled="provisioning" @tap="backToScan">{{ connectionLost ? '重新连接' : (mode === 'replace' ? '重新搜索' : '换一台') }}</button>
          </view>
          <view class="ga-surface ga-network-card">
            <uni-forms :model-value="form" label-position="top">
              <uni-forms-item name="ssid" label="Wi-Fi 名称">
                <template #label><text class="ga-field-label">Wi-Fi 名称</text></template>
                <view class="ga-device-input ga-ssid-row" :class="{ 'ga-device-input-focused': focusField === 'ssid' }">
                  <view class="ga-ssid-field">
                    <uni-easyinput v-model="form.ssid" placeholder="输入网络名称" :maxlength="32"
                      placeholder-style="color: #687C70; font-size: 14px;" :input-border="false" :disabled="provisioning"
                      :styles="inputStyles" primary-color="#246A54" @focus="focusField = 'ssid'" @blur="focusField = ''" />
                  </view>
                  <wifi-picker inline :disabled="provisioning" @current="onCurrentWifi" @select="onWifiPicked" />
                </view>
              </uni-forms-item>
              <uni-forms-item name="password" label="Wi-Fi 密码">
                <template #label><text class="ga-field-label">Wi-Fi 密码</text></template>
                <view class="ga-device-input" :class="{ 'ga-device-input-focused': focusField === 'password' }">
                  <uni-easyinput v-model="form.password" type="password" placeholder="输入网络密码" :maxlength="64"
                    placeholder-style="color: #687C70; font-size: 14px;" :input-border="false" :disabled="provisioning"
                    :styles="inputStyles" primary-color="#246A54" @focus="focusField = 'password'" @blur="focusField = ''" />
                </view>
              </uni-forms-item>
            </uni-forms>
            <view v-if="provisionStepText" class="ga-provision-step" :class="{ 'ga-provision-error': !provisioning }">
              <uni-icons :type="provisioning ? 'loop' : 'info'" size="17" :color="provisioning ? '#246A54' : '#83582B'" />
              <text>{{ provisionStepText }}</text>
            </view>
            <button class="ss-reset-button ga-primary" hover-class="ga-primary-pressed"
              :loading="provisioning" :disabled="provisioning || !connected || !writeChannel || !notifyChar || !form.ssid" @tap="submitProvision">
              {{ provisioning ? '正在连接 Wi-Fi…' : (mode === 'replace' ? '确认更换' : '连接 Wi-Fi') }}
            </button>
          </view>
          <view v-if="!writeChannel || !notifyChar || connectionLost" class="ga-warn">
            <text class="ga-warn-text">{{ connectionLost ? '请让雷达重新进入配网模式，再连接蓝牙。' : '暂时无法配置这台设备，请尝试重新连接。' }}</text>
            <button v-if="servicesDump.length" class="ss-reset-button ga-diagnostics" @tap="showDiagnostics = !showDiagnostics">
              {{ showDiagnostics ? '收起配网详情' : '查看配网详情' }}
              <uni-icons :type="showDiagnostics ? 'up' : 'down'" size="14" color="#83582B" />
            </button>
            <view v-if="showDiagnostics">
              <view v-for="(row, i) in servicesDump" :key="i" class="ga-warn-row">{{ row }}</view>
            </view>
          </view>
        </view>

        <!-- 第 3 步：选守护对象（仅添加流程） -->
        <view v-else-if="phase === 'subject'" class="ga-identify">
          <uni-card margin="0" spacing="0" padding="20px" :is-shadow="false" :border="false">
            <view class="ga-step-head">
              <text class="ga-step-title">选择守护对象</text>
            </view>
            <text class="ga-identify-hint">雷达已连接 WiFi，完成绑定后可在设备页查看在线状态。</text>
            <view v-if="loadingSubjects" class="ga-subject-state">正在读取守护对象…</view>
            <button v-else-if="subjectsError" class="ss-reset-button ga-subject-state ga-reload" @tap="loadSubjects">
              <uni-icons type="refreshempty" :size="16" color="#246A54" />
              <text>加载失败，点击重试</text>
            </button>
            <view v-else-if="!subjects.length" class="ga-subject-state">还没有守护对象，可在下方创建。</view>
            <scroll-view v-else scroll-y class="ga-subject-list"
              :style="{ height: Math.min(subjects.length, 3) * 51 + 'px' }">
              <button v-for="item in subjects" :key="item.subjectId" class="ss-reset-button ga-subject-item"
                :class="{ 'ga-subject-selected': selectedSubject === item.subjectId }"
                :disabled="creating || confirming || hubBinding" @tap="selectedSubject = item.subjectId">
                <view class="ga-subject-avatar"><uni-icons type="person" :size="16" color="#246A54" /></view>
                <text class="ga-subject-name">{{ item.name }}</text>
                <uni-icons :type="selectedSubject === item.subjectId ? 'checkbox-filled' : 'circle'"
                  :size="20" :color="selectedSubject === item.subjectId ? '#246A54' : '#81958A'" />
              </button>
            </scroll-view>
            <text class="ga-form-label ga-create-label">新建守护对象</text>
            <view class="ga-create">
              <view class="ga-device-input ga-create-field">
                <uni-easyinput v-model="newSubjectName" placeholder="例如：爸爸" :maxlength="64"
                  placeholder-style="color: #586E62; font-size: 15px;" :input-border="false"
                  :styles="inputStyles" :disabled="creating || confirming || hubBinding" primary-color="#246A54"
                  @confirm="createSubject" />
              </view>
              <button class="ss-reset-button ga-create-btn"
                :disabled="creating || confirming || hubBinding || loadingSubjects || !newSubjectName.trim()" @tap="createSubject">
                {{ creating ? '创建中…' : '创建' }}
              </button>
            </view>
            <view class="ga-create ga-hub-create">
              <view class="ga-device-input ga-create-field">
                <uni-easyinput v-model="newSubjectHub" placeholder="主控设备编号（可选）" :maxlength="64"
                  placeholder-style="color: #586E62; font-size: 14px;" :input-border="false"
                  :styles="inputStyles" :disabled="creating || confirming || hubBinding" primary-color="#246A54"
                  @confirm="createSubject" />
              </view>
            </view>
            <button class="ss-reset-button ga-primary" hover-class="ga-primary-pressed"
              :disabled="confirming || hubBinding || creating || loadingSubjects || subjectsError || !selectedSubject" @tap="confirmSubject">
              {{ confirming ? '正在绑定…' : '完成添加' }}
            </button>
            <view v-if="hubBlockVisible" class="ga-hub-block">
              <text class="ga-hub-label">绑定主控设备</text>
              <text class="ga-hub-hint">该守护对象还没有主控设备。输入主控设备编号，绑定后自动继续。</text>
              <view class="ga-create">
                <view class="ga-device-input ga-create-field">
                  <uni-easyinput v-model="hubSerial" placeholder="主控设备编号" :maxlength="64"
                    placeholder-style="color: #586E62; font-size: 15px;" :input-border="false"
                    :styles="inputStyles" :disabled="hubBinding" primary-color="#246A54"
                    @confirm="bindHubAndContinue" />
                </view>
              </view>
              <button class="ss-reset-button ga-primary" hover-class="ga-primary-pressed"
                :disabled="hubBinding || !hubSerial.trim()" @tap="bindHubAndContinue">
                {{ hubBinding ? '正在绑定…' : '绑定主控并继续' }}
              </button>
            </view>
          </uni-card>
        </view>
      </view>
    </view>
  </s-layout>
</template>
<script>
  import { DeviceApi } from '@/sheep/guard/devices';
  import { goGuard } from '@/sheep/guard/demo';
  import { createYunfanProvisioning, encodeYunfanWifi } from '@/sheep/guard/yunfan-ble';

  const YUNFAN_BLE_NAME = 'Radar_BLE';
  // FDV6-W 已用 Windows 真机跑通的 BK BLE WIFI 通道。
  const SERVICE_UUID_HEX = 'FFFF';
  const WRITE_UUID_HEX = 'FF01';
  const NOTIFY_UUID_HEX = 'FF02';

  function promisify(fn, options) {
    return new Promise((resolve, reject) => { fn({ ...(options || {}), success: resolve, fail: reject }); });
  }
  function sleep(ms) { return new Promise((resolve) => setTimeout(resolve, ms)); }
  /** 16-bit UUID 归一匹配：兼容 0xFFFF、0000ffff-0000-1000-8000-00805f9b34fb（带/不带横线）三种形态. */
  function matchUuid(uuid, hex16) {
    const u = String(uuid || '').toLowerCase().replace(/-/g, '');
    const h = hex16.toLowerCase();
    const canon = ('0000' + h + '000010008000' + '00805f9b34fb');
    return u === h || u === canon || u === '0x' + h;
  }
  export default {
    data() {
      return {
        mode: 'add', deviceId: '', deviceName: '', serialNo: '',
        phase: 'scan',
        bleReady: false, scanning: false, startingScan: false, searchFinished: false,
        connecting: false, connectingDeviceId: '',
        deviceMap: {}, foundBuffer: {}, scanFlushTimer: null,
        connected: false, connectionLost: false, bleDeviceId: '',
        writeChannel: null, notifyChar: null,
        servicesDump: [], showDiagnostics: false,
        form: { ssid: '', password: '' },
        focusField: '', provisioning: false, provisionStepText: '',
        subjects: [], selectedSubject: null, presetSubject: null, loadingSubjects: false, subjectsError: false,
        newSubjectName: '', creating: false, confirming: false,
        newSubjectHub: '', hubBlockVisible: false, hubSerial: '', hubBinding: false,
        inputStyles: { disableColor: '#F6F8F4', borderColor: '#DDE6DC', color: '#233B32' },
      };
    },
    computed: {
      steps() {
        return this.mode === 'replace' ? ['连接设备', '选择网络'] : ['连接设备', '选择网络', '绑定对象'];
      },
      stepIndex() {
        return this.phase === 'scan' ? 0 : this.phase === 'form' ? 1 : 2;
      },
      sortedDevices() {
        return Object.values(this.deviceMap).sort((a, b) => b.rssi - a.rssi).slice(0, 20);
      },
      scanButtonText() {
        if (this.connecting) return '连接中…';
        if (this.startingScan) return '正在启动蓝牙…';
        if (this.scanning) return '停止搜索';
        return this.searchFinished ? '重新搜索' : '搜索附近设备';
      },
    },
    onLoad(query) {
      this.mode = query.mode === 'replace' ? 'replace' : 'add';
      this.deviceId = String(query.deviceId || '');
      this.deviceName = decodeURIComponent(query.deviceName || '');
      this.serialNo = decodeURIComponent(query.serialNo || '');
      // 2026-12-02 主控详情「绑定新子设备」：subjectId 预选守护对象（仍可改选）
      this.presetSubject = query.subjectId || null;
    },
    onUnload() {
      this._pageClosed = true;
      this._yunfanSession?.cancel('配网页已关闭');
      this._yunfanSession = null;
      this.teardownBle();
    },
    methods: {
      /** wifi-picker 组件选中回调：回填 SSID（扫描/过滤/排序/弹层都在组件里） */
      onCurrentWifi(item) {
        if (!this.provisioning && !this.form.ssid) this.form.ssid = item.SSID;
      },
      onWifiPicked(item) {
        this.form.ssid = item.SSID;
      },
      // ---------- step 1: scan & connect ----------
      async toggleScan() {
        if (this.connecting || this.startingScan) return;
        if (this.scanning) {
          await this.stopScan().catch((error) => this.bleFailToast(error, '停止搜索失败'));
          return;
        }
        this.startingScan = true;
        this.searchFinished = false;
        try {
          if (!this.bleReady) {
            await promisify(uni.openBluetoothAdapter, {});
            if (this._pageClosed) {
              uni.closeBluetoothAdapter({ fail: () => {} });
              return;
            }
            this.bleReady = true;
            this.registerBleListeners();
          }
          this.deviceMap = {}; this.foundBuffer = {};
          this.scanning = true;
          try {
            await promisify(uni.startBluetoothDevicesDiscovery, { allowDuplicatesKey: true });
            if (!this._pageClosed && this.scanning) {
              this._scanDeadline = setTimeout(() => {
                this.stopScan().catch((error) => this.bleFailToast(error, '停止搜索失败'));
              }, 20000);
            }
          } catch (e) { this.scanning = false; throw e; }
        } catch (error) {
          if (this._pageClosed) return;
          const diag = this.diagnoseBleOpenFail();
          if (diag.openSettings) {
            uni.showModal({
              title: '微信蓝牙权限被拒绝',
              content: '需要在系统设置中允许微信使用蓝牙。设置完成后回到本页重试。',
              confirmText: '去设置',
              success: (res) => {
                if (res.confirm && typeof wx !== 'undefined' && typeof wx.openAppAuthorizeSetting === 'function') {
                  wx.openAppAuthorizeSetting({ fail: () => {} });
                }
              },
            });
            return;
          }
          this.bleFailToast(diag.hint ? { message: diag.hint } : error, '蓝牙初始化失败');
        } finally {
          this.startingScan = false;
        }
      },
      async stopScan() {
        clearTimeout(this._scanDeadline);
        this._scanDeadline = null;
        if (this.scanFlushTimer) { clearTimeout(this.scanFlushTimer); this.scanFlushTimer = null; }
        if (!this.scanning) return;
        this.deviceMap = { ...this.deviceMap, ...this.foundBuffer };
        this.foundBuffer = {};
        this.scanning = false;
        this.searchFinished = true;
        await promisify(uni.stopBluetoothDevicesDiscovery, {});
      },
      onDeviceFound(res) {
        if (!this.scanning) return;
        for (const device of res.devices || []) {
          if (!device.deviceId) continue;
          const names = [device.name, device.localName].map((value) => String(value || '').trim());
          // 云帆配网态广播名固定 Radar_BLE（厂商配网指南 §1），非目标设备直接忽略
          const radarName = names.find((value) => value.toLowerCase().includes(YUNFAN_BLE_NAME.toLowerCase()));
          if (!radarName) continue;
          const rssi = Number(device.rssi ?? device.RSSI) || -100;
          const prev = this.foundBuffer[device.deviceId] || this.deviceMap[device.deviceId];
          this.foundBuffer[device.deviceId] = {
            deviceId: device.deviceId, name: radarName,
            rssi: prev ? Math.round(prev.rssi * 0.6 + rssi * 0.4) : rssi,
          };
        }
        if (!this.scanFlushTimer) {
          this.scanFlushTimer = setTimeout(() => {
            this.scanFlushTimer = null;
            if (!this.scanning) { this.foundBuffer = {}; return; }
            if (Object.keys(this.foundBuffer).length) {
              this.deviceMap = { ...this.deviceMap, ...this.foundBuffer };
              this.foundBuffer = {};
            }
          }, 500);
        }
      },
      async pickDevice(item) {
        if (this.connecting || !this.deviceMap[item.deviceId]) return;
        this.connecting = true;
        this.connectingDeviceId = item.deviceId;
        try {
          await this.stopScan();
          await promisify(uni.createBLEConnection, { deviceId: item.deviceId, timeout: 15000 });
          this.bleDeviceId = item.deviceId;
          this.connected = true;
          this.connectionLost = false;
          try {
            if ((uni.getSystemInfoSync() || {}).platform === 'android') {
              await promisify(uni.setBLEMTU, { deviceId: this.bleDeviceId, mtu: 256 }).catch(() => {});
            }
          } catch (e) { /* 按系统协商的 MTU 尝试写入完整协议帧。 */ }
          await this.discoverYunfanCharacteristics();
          this.phase = 'form';
        } catch (error) {
          this.connected = false;
          if (this.bleDeviceId) { uni.closeBLEConnection({ deviceId: this.bleDeviceId, fail: () => {} }); this.bleDeviceId = ''; }
          this.bleFailToast(error, '连接失败');
        } finally {
          this.connecting = false;
          this.connectingDeviceId = '';
        }
      },
      async discoverYunfanCharacteristics() {
        this.servicesDump = [];
        this.showDiagnostics = false;
        this.writeChannel = this.notifyChar = null;
        const { services = [] } = await promisify(uni.getBLEDeviceServices, { deviceId: this.bleDeviceId });
        for (const service of services) {
          const isProvisioningService = matchUuid(service.uuid, SERVICE_UUID_HEX);
          let characteristics;
          try {
            ({ characteristics = [] } = await promisify(uni.getBLEDeviceCharacteristics, {
              deviceId: this.bleDeviceId, serviceId: service.uuid,
            }));
          } catch (error) {
            if (isProvisioningService) throw error;
            this.servicesDump.push(`服务 ${service.uuid} | 读取特征失败`);
            continue;
          }
          for (const characteristic of characteristics) {
            const props = characteristic.properties || characteristic.props || {};
            const properties = Object.keys(props).filter((key) => props[key]).join(',');
            this.servicesDump.push(`服务 ${service.uuid} | 特征 ${characteristic.uuid} | ${properties}`);
            if (!isProvisioningService) continue;
            const channel = { serviceId: service.uuid, characteristicId: characteristic.uuid };
            if (matchUuid(characteristic.uuid, WRITE_UUID_HEX) && (props.write || props.writeDefault)) {
              this.writeChannel = channel;
            }
            if (matchUuid(characteristic.uuid, NOTIFY_UUID_HEX) && (props.notify || props.indicate)) {
              this.notifyChar = channel;
            }
          }
        }
      },
      async enableNotify() {
        await promisify(uni.notifyBLECharacteristicValueChange, {
          deviceId: this.bleDeviceId, ...this.notifyChar, state: true,
        });
      },
      registerBleListeners() {
        this._onDeviceFound = (res) => this.onDeviceFound(res);
        this._onValueChanged = (res) => this.onValueChanged(res);
        this._onConnState = (res) => this.onConnectionStateChange(res);
        this._onAdapterState = (res) => { if (this.bleReady && !res.available) this.onAdapterLost(); };
        uni.onBluetoothDeviceFound(this._onDeviceFound);
        uni.onBLECharacteristicValueChange(this._onValueChanged);
        uni.onBLEConnectionStateChange(this._onConnState);
        uni.onBluetoothAdapterStateChange(this._onAdapterState);
      },
      unregisterBleListeners() {
        if (this._onDeviceFound && uni.offBluetoothDeviceFound) uni.offBluetoothDeviceFound(this._onDeviceFound);
        if (this._onValueChanged && uni.offBLECharacteristicValueChange) uni.offBLECharacteristicValueChange(this._onValueChanged);
        if (this._onConnState && uni.offBLEConnectionStateChange) uni.offBLEConnectionStateChange(this._onConnState);
        if (this._onAdapterState && uni.offBluetoothAdapterStateChange) uni.offBluetoothAdapterStateChange(this._onAdapterState);
        this._onDeviceFound = this._onValueChanged = this._onConnState = this._onAdapterState = null;
      },
      onValueChanged(res) {
        if (res.deviceId !== this.bleDeviceId
            || !matchUuid(res.characteristicId, NOTIFY_UUID_HEX)
            || (res.serviceId && !matchUuid(res.serviceId, SERVICE_UUID_HEX))) return;
        this._yunfanSession?.receive(res.value);
      },
      onConnectionStateChange(res) {
        if (!this.connected || res.deviceId !== this.bleDeviceId || res.connected) return;
        this.connected = false;
        this.connectionLost = true;
        if (this.provisioning) {
          this._yunfanSession?.disconnected();
          return;
        }
        if (this.phase === 'form') {
          uni.showToast({ title: '蓝牙连接已断开，请重新长按设备进入配网模式', icon: 'none' });
          this.phase = 'scan';
          this.writeChannel = this.notifyChar = null;
          this.bleDeviceId = '';
        }
      },
      onAdapterLost() {
        this._yunfanSession?.cancel('系统蓝牙已关闭，请重新连接设备');
        clearTimeout(this._scanDeadline);
        this._scanDeadline = null;
        this.bleReady = false; this.scanning = false; this.connected = false; this.connectionLost = true;
        this.phase = 'scan';
      },
      backToScan() {
        if (this.provisioning) return;
        this.teardownBle();
        this.phase = 'scan';
      },
      teardownBle() {
        this.stopScan().catch(() => {});
        this.unregisterBleListeners();
        if (this.bleDeviceId) {
          uni.closeBLEConnection({ deviceId: this.bleDeviceId, fail: () => {} });
          this.bleDeviceId = '';
        }
        if (this.bleReady) {
          uni.closeBluetoothAdapter({ fail: () => {} });
          this.bleReady = false;
        }
        this.connected = false;
        this.writeChannel = this.notifyChar = null;
      },
      // ---------- step 2: BK BLE WIFI 配网 ----------
      async submitProvision() {
        if (this.provisioning || !this.connected || !this.writeChannel || !this.notifyChar) return;
        let credentials;
        try {
          credentials = encodeYunfanWifi(this.form.ssid, this.form.password);
        } catch (error) {
          this.bleFailToast(error, '请检查 WiFi 参数');
          return;
        }
        this.provisioning = true;
        this.provisionStepText = '正在订阅雷达配网回包…';
        const deviceId = this.bleDeviceId;
        const channel = this.writeChannel;
        const session = createYunfanProvisioning(
          (value) => promisify(uni.writeBLECharacteristicValue, {
            deviceId, ...channel, value, writeType: 'write',
          }),
          (step) => { this.provisionStepText = step; },
        );
        try {
          this._yunfanSession = session;
          await this.enableNotify();
          // 给 Android 通知订阅留出时间，再开始写入。
          await sleep(250);
          await session.run(credentials);
          if (this._yunfanSession !== session) return;
          this.provisionStepText = '';
          this.form.password = '';
          uni.showToast({ title: '雷达已连接 WiFi', icon: 'success', duration: 2000 });
          this.teardownBle();
          if (this.mode === 'replace') {
            uni.navigateBack({ fail: () => goGuard('device/detail', { id: this.deviceId }) });
          } else {
            this.phase = 'subject';
            this.newSubjectName = '我的守护';
            this.newSubjectHub = '';
            this.hubBlockVisible = false;
            this.hubSerial = '';
            this.loadSubjects();
          }
        } catch (error) {
          if (this._yunfanSession !== session) return;
          this.provisionStepText = error.message || error.errMsg || '配网失败，请重新扫描设备';
          this.bleFailToast(error, this.provisionStepText);
        } finally {
          if (this._yunfanSession === session) this._yunfanSession = null;
          this.provisioning = false;
        }
      },
      // ---------- step 3: subject bind（与 add.vue 同契约） ----------
      async loadSubjects() {
        if (this.loadingSubjects) return;
        this.loadingSubjects = true;
        this.subjectsError = false;
        try {
          const response = await DeviceApi.mySubjectList();
          this.subjects = response?.list || [];
          if (this.presetSubject && !this.selectedSubject && this.subjects.some(s => s.subjectId === this.presetSubject))
            this.selectedSubject = this.presetSubject;
        } catch (e) {
          this.subjects = [];
          this.subjectsError = true;
        } finally {
          this.loadingSubjects = false;
        }
      },
      async createSubject() {
        if (this.creating || this.confirming || this.loadingSubjects) return;
        const name = String(this.newSubjectName || '').trim();
        if (!name) { uni.showToast({ title: '请输入角色名称', icon: 'none' }); return; }
        const hub = String(this.newSubjectHub || '').trim().replace(/^s\/n\s*[:：]?\s*/i, '');
        this.creating = true;
        try {
          const created = await DeviceApi.createSubject(name);
          this.newSubjectName = '';
          if (hub && created && created.subjectId) {
            try {
              await DeviceApi.bindSubjectHub(created.subjectId, hub);
              this.newSubjectHub = '';
            } catch (error) {
              uni.showToast({ title: '守护对象已创建；主控绑定失败：' + (error.message || '可稍后补绑'), icon: 'none' });
            }
          }
          await this.loadSubjects();
          if (created && created.subjectId) this.selectedSubject = created.subjectId;
        } catch (error) {
          uni.showToast({ title: error.message || '创建失败', icon: 'none' });
        } finally {
          this.creating = false;
        }
      },
      async confirmSubject() {
        if (this.confirming || this.creating || this.loadingSubjects || this.subjectsError ||
            !this.selectedSubject || !this.deviceId) return;
        this.confirming = true;
        let needsHub = false;
        const subjectId = this.selectedSubject;
        const deviceId = this.deviceId;
        const hub = String(this.hubSerial || this.newSubjectHub || this.serialNo || '')
          .trim().replace(/^s\/n\s*[:：]?\s*/i, '');
        try {
          try {
            await DeviceApi.bindSubjectDevice(deviceId, subjectId);
          } catch (error) {
            if (!/未绑定主控/.test(error?.message || '')) throw error;
            needsHub = true;
            this.hubSerial = hub;
            if (!hub) throw error;
            await DeviceApi.bindSubjectHub(subjectId, hub);
            await DeviceApi.bindSubjectDevice(deviceId, subjectId);
          }
          this.hubBlockVisible = false;
          this.hubSerial = '';
          uni.showToast({ title: '添加完成', icon: 'success' });
          setTimeout(() => goGuard('device/list'), 400);
        } catch (error) {
          if (needsHub) this.hubBlockVisible = true;
          uni.showToast({ title: error.message || '绑定失败', icon: 'none' });
        } finally {
          this.confirming = false;
        }
      },
      async bindHubAndContinue() {
        if (this.hubBinding || this.confirming || !this.selectedSubject || !this.deviceId) return;
        const serial = String(this.hubSerial || '').trim().replace(/^s\/n\s*[:：]?\s*/i, '');
        if (!serial) { uni.showToast({ title: '请输入主控设备编号', icon: 'none' }); return; }
        this.hubBinding = true;
        try {
          await DeviceApi.bindSubjectHub(this.selectedSubject, serial);
          this.hubSerial = '';
          uni.showToast({ title: '主控已绑定', icon: 'success' });
          await this.confirmSubject();
        } catch (error) {
          uni.showToast({ title: error.message || '主控绑定失败', icon: 'none' });
        } finally {
          this.hubBinding = false;
        }
      },
      // ---------- misc ----------
      diagnoseBleOpenFail() {
        // #ifdef MP-WEIXIN
        try {
          if (typeof wx !== 'undefined') {
            if (typeof wx.getSystemSetting === 'function') {
              const sys = wx.getSystemSetting();
              if (sys && sys.bluetoothEnabled === false) {
                return { hint: '手机蓝牙未打开，请在系统设置中开启蓝牙后重试', openSettings: false };
              }
            }
            if (typeof wx.getAppAuthorizeSetting === 'function') {
              const auth = wx.getAppAuthorizeSetting();
              if (auth && auth.bluetoothAuthorized === 'denied') {
                return { hint: '微信的蓝牙权限已被拒绝，请在系统设置中开启后重试', openSettings: true };
              }
            }
          }
        } catch (e) { /* best effort */ }
        // #endif
        return { hint: '', openSettings: false };
      },
      bleFailToast(error, fallback) {
        const message = (error && (error.message || error.errMsg)) || fallback;
        const friendly = /auth|denied|permission/i.test(String(message)) ? '请授权蓝牙权限后重试' : message;
        uni.showToast({ title: friendly, icon: 'none', duration: 2500 });
      },
      shortId(deviceId) {
        const value = String(deviceId || '');
        return value.length > 12 ? '…' + value.slice(-10) : value;
      },
      signalLabel(rssi) {
        if (rssi >= -60) return '信号强';
        if (rssi >= -75) return '信号良好';
        return '信号较弱';
      },
    },
  };
</script>
<style lang="scss" scoped>
  @import '@/sheep/guard/styles/ble-provision.scss';
</style>
