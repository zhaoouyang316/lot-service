<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" :guardShowMenu="false" navbar="normal"
    color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{ color: '#F6F7F3' }" :title="pageTitle">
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
              <text class="ga-eyebrow">{{ deviceName || '维森智能床垫' }}</text>
              <text class="ga-page-title">连接设备蓝牙</text>
              <text class="ga-scan-id" v-if="serialNo">设备编号 {{ serialNo }}</text>
            </view>
            <view class="ga-radar-stage" aria-hidden="true">
              <view class="ga-mattress"><view class="ga-mattress-seam" /><view class="ga-mattress-dot" /></view>
            </view>
          </view>

          <view class="ga-guide">
            <view class="ga-guide-icon"><uni-icons type="info" size="20" color="#246A54" /></view>
            <view>
              <text class="ga-guide-title">让设备进入配网模式</text>
              <text class="ga-guide-text">确认床垫已通电，长按电源键进入配网模式。</text>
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
                  <text class="ga-device-name">{{ item.name || '维森智能床垫' }}</text>
                  <text class="ga-device-mac">{{ item.sn === serialNo ? '当前设备 · ' : '' }}{{ item.sn }}</text>
                </view>
                <text class="ga-device-signal">{{ connecting && item.deviceId === connectingDeviceId ? '连接中…' : signalLabel(item.RSSI) }}</text>
                <uni-icons type="right" size="15" color="#5C7467" />
              </button>
            </view>
          </view>
          <view v-else-if="scanning || searched" class="ga-scan-status">
            <text class="ga-scan-status-title">{{ scanning ? '正在搜索附近的设备' : '暂未找到床垫' }}</text>
            <text class="ga-guide-text">{{ scanning ? '请让手机靠近床垫。' : '请确认手机蓝牙已打开，床垫已进入配网模式。' }}</text>
          </view>
          <button class="ss-reset-button ga-search"
            hover-class="ga-search-pressed" :disabled="connecting" @tap="toggleScan">
            <uni-icons v-if="!connecting" :type="scanning ? 'closeempty' : 'search'" size="20" color="#246A54" />
            <text>{{ scanButtonText }}</text>
          </button>
        </view>

        <view v-else-if="phase === 'form'" class="ga-network">
          <view class="ga-section-head">
            <text class="ga-page-title">{{ mode === 'replace' ? '选择新网络' : '连接 Wi-Fi' }}</text>
            <text class="ga-guide-text">{{ mode === 'replace' ? '选择床垫要连接的 2.4 GHz 网络。' : '选择家庭的 2.4 GHz 网络，让床垫保持在线。' }}</text>
          </view>
          <view class="ga-device-strip">
            <view class="ga-list-icon"><uni-icons type="link" size="19" color="#246A54" /></view>
            <view class="ga-device-info">
              <text class="ga-device-name">{{ deviceName || '维森智能床垫' }}</text>
              <text class="ga-strip-status">{{ connected ? '蓝牙已连接' : '蓝牙已断开' }}</text>
            </view>
            <button class="ss-reset-button ga-step-switch" :disabled="provisioning" @tap="backToScan">{{ mode === 'replace' ? '重新搜索' : '换一台' }}</button>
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
                  <uni-easyinput v-model="form.password" type="password" placeholder="输入网络密码" :maxlength="32"
                    placeholder-style="color: #687C70; font-size: 14px;" :input-border="false" :disabled="provisioning"
                    :styles="inputStyles" primary-color="#246A54" @focus="focusField = 'password'" @blur="focusField = ''" />
                </view>
              </uni-forms-item>
            </uni-forms>
            <text v-if="mode === 'replace'" class="ga-network-note">更换后床垫会自动连接新网络。</text>
            <view v-if="mode !== 'replace'" class="ga-advanced">
              <button class="ss-reset-button ga-advanced-toggle" :disabled="provisioning" @tap="showAdvanced = !showAdvanced">
                <uni-icons type="gear" size="18" color="#246A54" />
                <text>服务器设置</text>
                <uni-icons :type="showAdvanced ? 'up' : 'down'" size="14" color="#52695D" />
              </button>
              <view v-show="showAdvanced" class="ga-advanced-fields">
                <uni-forms :model-value="form" label-position="top">
                  <uni-forms-item name="host" label="服务器地址">
                    <template #label><text class="ga-field-label">服务器地址</text></template>
                    <view class="ga-device-input">
                      <uni-easyinput v-model="form.host" placeholder="域名或 IP" :maxlength="101" :input-border="false"
                        :disabled="provisioning" :styles="inputStyles" primary-color="#246A54" />
                    </view>
                  </uni-forms-item>
                  <uni-forms-item name="port" label="端口">
                    <template #label><text class="ga-field-label">端口</text></template>
                    <view class="ga-device-input">
                      <uni-easyinput v-model="form.port" placeholder="端口号" type="number" :maxlength="5" :input-border="false"
                        :disabled="provisioning" :styles="inputStyles" primary-color="#246A54" />
                    </view>
                  </uni-forms-item>
                </uni-forms>
              </view>
            </view>
            <view v-if="log" class="ga-provision-step" :class="{ 'ga-provision-error': !provisioning }">
              <uni-icons :type="provisioning ? 'loop' : 'info'" size="17" :color="provisioning ? '#246A54' : '#83582B'" />
              <text>{{ log }}</text>
            </view>
            <button class="ss-reset-button ga-primary" hover-class="ga-primary-pressed"
              :loading="provisioning" :disabled="provisioning || !connected || !form.ssid || !form.password" @tap="submitConfig">
              {{ provisioning ? '正在连接 Wi-Fi…' : (mode === 'replace' ? '确认更换' : '连接 Wi-Fi') }}
            </button>
          </view>
        </view>

        <!-- 第 3 步：选守护对象 -->
        <view v-else class="ga-identify ga-block">
          <uni-card margin="0" spacing="0" padding="20px" :is-shadow="false" :border="false">
            <view class="ga-step-head">
              <text class="ga-step-title">选择守护对象</text>
            </view>
            <text class="ga-identify-hint">网络已配置。选择要绑定这台床垫的守护对象。</text>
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
  // 2026-11-25 厂商 ws 方案直译页（A/B 对照用；原增强版见 ble-provision.vue「维森1.0」）。
  // 协议行为 100% 取自厂商 utils（weisensing-ws/ 原样拷贝）：
  //   扫描 = 名字含 10 位数字（不看 UUID）；连接 = 10s 超时 + Android MTU 256；
  //   特征 = services[0] 首个 write/notify；发送 = 整帧单次写；
  //   接收 = hex 流 a66a+LEN 重组（不校验 CRC）；成功 = 0x28/0x29 回读比对。
  // 与维森1.0 的差异即 1.0 的增强项：R2 UUID 过滤、FF01 特征偏好、RX CRC 校验、
  // 0x94 序列号门禁、回执超时。此页仅微信小程序端可用（bleManager 用 wx.*）。
  import { DeviceApi } from '@/sheep/guard/devices';
  import { goGuard } from '@/sheep/guard/demo';
  import * as bleMgr from '@/sheep/guard/weisensing-ws/bleManager.js';
  import {
    cmdWifi, cmdSetServerA, parseFrame, decodeWifiAck, decodeServerAck, MAT,
  } from '@/sheep/guard/weisensing-ws/command.js';

  const DEFAULT_SERVER = { host: 'example.invalid', port: '8268' };
  const ACK_SOFT_TIMEOUT_MS = 15000; // 厂商页面无超时（无应答会一直转圈）；此软超时仅复位按钮不改变协议判定

  export default {
    data() {
      return {
        deviceId: '', deviceName: '', serialNo: '',
        mode: 'add', // add：添加设备配网（三步）；replace：更换 WiFi（两步，只发 0x88 不动服务器）
        phase: 'scan', searched: false, showAdvanced: false,
        scanning: false, connecting: false, connected: false,
        devices: [], connectingDeviceId: '', focusField: '',
        form: { ssid: '', password: '', host: DEFAULT_SERVER.host, port: DEFAULT_SERVER.port },
        provisioning: false, log: '',
        wifiAcked: false, serverAcked: false, lastSentServer: null, ackTimer: null,
        subjects: [], selectedSubject: null, presetSubject: null, loadingSubjects: false, subjectsError: false,
        newSubjectName: '', creating: false, confirming: false,
        hubBlockVisible: false, hubSerial: '', hubBinding: false,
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
      pageTitle() {
        return this.mode === 'replace' ? '更换 Wi-Fi' : '维森蓝牙配网';
      },
      sortedDevices() {
        return [...this.devices].sort((a, b) => Number(b.sn === this.serialNo) - Number(a.sn === this.serialNo));
      },
      scanButtonText() {
        if (this.connecting) return '连接中…';
        return this.scanning ? '停止搜索' : '开始搜索';
      },
    },
    onLoad(query) {
      this.deviceId = String(query.deviceId || '');
      this.deviceName = decodeURIComponent(query.deviceName || '');
      this.serialNo = decodeURIComponent(query.serialNo || '');
      this.mode = query.mode === 'replace' ? 'replace' : 'add';
      // 2026-12-02 主控详情「绑定新子设备」：subjectId 预选守护对象（仍可改选）
      this.presetSubject = query.subjectId || null;
      this.offState = bleMgr.subscribe((s) => {
        this.scanning = s.scanning;
        this.connecting = s.connecting;
        this.connected = s.connected;
        this.devices = s.devices;
        if (!s.connected && this.phase === 'form' && !this.provisioning) {
          this.phase = 'scan';
          this.log = '';
        }
      });
    },
    onShow() {
      this.offFrame = bleMgr.onFrame((hex) => this.handleFrame(hex));
    },
    onHide() { this.offFrame && this.offFrame(); this.offFrame = null; },
    onUnload() {
      this.clearAckTimer();
      this.offFrame && this.offFrame();
      this.offState && this.offState();
      bleMgr.disconnect();
    },
    methods: {
      signalLabel(rssi) {
        if (typeof rssi !== 'number' || rssi >= 0) return '';
        if (rssi >= -55) return '信号强';
        return rssi >= -70 ? '信号良好' : '信号较弱';
      },
      // ---------- step 1: scan & connect ----------
      async toggleScan() {
        if (this.scanning) { bleMgr.stopScan(); return; }
        try {
          this.searched = true;
          await bleMgr.startScan();
        } catch (error) {
          uni.showToast({ title: error.message || '扫描失败', icon: 'none' });
        }
      },
      async pickDevice(item) {
        if (this.connecting) return;
        this.connectingDeviceId = item.deviceId;
        try {
          this.log = '';
          await bleMgr.connect(item.deviceId, 10000);
          uni.showToast({ title: '连接成功', icon: 'success' });
          this.phase = 'form';
        } catch (error) {
          uni.showToast({ title: '连接失败：' + (error.message || error.errMsg || '未知错误'), icon: 'none', duration: 2000 });
        } finally {
          this.connectingDeviceId = '';
        }
      },
      backToScan() {
        if (this.provisioning) return;
        bleMgr.disconnect();
        this.phase = 'scan';
        this.log = '';
      },
      /** wifi-picker 组件选中回调：回填 SSID（列表/过滤/排序都在组件里） */
      onCurrentWifi(item) {
        if (!this.provisioning && !this.form.ssid) this.form.ssid = item.SSID;
      },
      onWifiPicked(item) {
        this.form.ssid = item.SSID;
        this.log = '';
      },
      // ---------- step 2: 0x88 / 0x89（厂商 pages/config + pages/server 行为）----------
      async submitConfig() {
        const { ssid, password, host, port } = this.form;
        if (!ssid) { uni.showToast({ title: '请输入WiFi名称', icon: 'none' }); return; }
        if (!password) { uni.showToast({ title: '请输入WiFi密码', icon: 'none' }); return; }
        const portNumber = parseInt(port, 10);
        if (isNaN(portNumber) || portNumber < 1 || portNumber > 65535) {
          uni.showToast({ title: '端口不合法', icon: 'none' }); return;
        }
        this.wifiAcked = false;
        this.serverAcked = false;
        this.provisioning = true;
        this.log = '正在将 Wi-Fi 设置发送给床垫…';
        try {
          const cell = cmdWifi(ssid, password);
          await bleMgr.write(cell);
          this.armAckTimer();
        } catch (err) {
          this.provisioning = false;
          this.log = '发送失败，请重试。';
          uni.showToast({ title: '发送失败：' + (err.errMsg || err.message), icon: 'none' });
        }
      },
      armAckTimer() {
        this.clearAckTimer();
        this.ackTimer = setTimeout(() => {
          if (this.provisioning) {
            this.provisioning = false;
            this.log = '床垫暂未响应，请确认蓝牙已连接后重试。';
          }
        }, ACK_SOFT_TIMEOUT_MS);
      },
      clearAckTimer() {
        if (this.ackTimer) { clearTimeout(this.ackTimer); this.ackTimer = null; }
      },
      handleFrame(hex) {
        const f = parseFrame(hex);
        if (!f) return;

        if (f.cmd === MAT.WIFI_ACK) {
          if (this.wifiAcked) return;
          this.wifiAcked = true;

          const echoed = decodeWifiAck(f.data);
          if (echoed.ssid === this.form.ssid && echoed.pwd === this.form.password) {
            this.clearAckTimer();
            if (this.mode === 'replace') {
              // 2026-12-02 更换 WiFi：0x28 回读一致即完成（不动服务器配置），断开返回详情页
              this.provisioning = false;
              this.log = '更换成功，床垫正在重新连接。';
              uni.showToast({ title: '更换成功', icon: 'success' });
              bleMgr.disconnect();
              setTimeout(() => uni.navigateBack(), 1200);
              return;
            }
            this.sendServer();
          } else {
            this.provisioning = false;
            this.clearAckTimer();
            this.log = '';
            uni.showModal({
              title: '配网异常',
              content: '床垫返回的网络配置与输入不符。请核对 Wi-Fi 名称和密码后重试。',
              showCancel: false,
            });
          }
          return;
        }

        if (f.cmd === MAT.SERVER_ACK) {
          if (this.serverAcked) return;
          this.serverAcked = true;
          this.clearAckTimer();

          const echo = decodeServerAck(f.data);
          const sent = this.lastSentServer || { ip: this.form.host, port: parseInt(this.form.port, 10) };
          const ok = String(sent.ip + ':' + sent.port) === String(echo.ip + ':' + echo.port);
          this.provisioning = false;
          if (ok) {
            this.log = '';
            uni.showToast({ title: '配置成功', icon: 'success' });
            bleMgr.disconnect();
            this.phase = 'subject';
            this.newSubjectName = '我的守护';
            this.hubBlockVisible = false;
            this.hubSerial = '';
            this.loadSubjects();
          } else {
            this.log = '床垫返回的服务器设置与输入不符。';
            uni.showModal({
              title: '服务器设置异常',
              content: '下发：' + sent.ip + ':' + sent.port + '\n回读：' + echo.ip + ':' + echo.port,
              showCancel: false,
            });
          }
        }
      },
      async sendServer() {
        // WiFi 回读一致后紧接着下发 0x89（厂商 server 页逻辑）
        const ip = this.form.host.trim();
        const port = parseInt(this.form.port, 10);
        this.lastSentServer = { ip, port };
        this.log = '正在配置服务器…';
        try {
          await bleMgr.write(cmdSetServerA(ip, port));
          this.armAckTimer();
        } catch (err) {
          this.provisioning = false;
          this.lastSentServer = null;
          this.log = '服务器设置发送失败，请重试。';
          uni.showToast({ title: '发送失败', icon: 'none' });
        }
      },
      // ---------- step 3: subject bind（业务必经，与 维森1.0 相同契约）----------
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
        this.creating = true;
        try {
          const created = await DeviceApi.createSubject(name);
          this.newSubjectName = '';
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
        const hub = String(this.hubSerial || this.serialNo || '').trim().replace(/^s\/n\s*[:：]?\s*/i, '');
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
    },
  };
</script>
<style lang="scss" scoped>
  @import '@/sheep/guard/styles/ble-provision.scss';
</style>
