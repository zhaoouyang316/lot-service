<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" :guardShowMenu="false" navbar="normal"
    color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{ color: '#F6F7F3' }" title="维森蓝牙配网">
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
                :disabled="scanning || connecting" @tap="pickDevice(item)">
                <view class="ga-list-icon"><uni-icons type="link" size="20" color="#246A54" /></view>
                <view class="ga-device-info">
                  <text class="ga-device-name">{{ item.name || '维森智能床垫' }}</text>
                  <text class="ga-device-mac">{{ item.target ? '当前设备 · ' : '' }}{{ shortId(item.deviceId) }}</text>
                </view>
                <text class="ga-device-signal">{{ connecting && item.deviceId === connectingDeviceId ? '连接中…' : signalLabel(item.rssi) }}</text>
                <uni-icons type="right" size="15" color="#5C7467" />
              </button>
            </view>
          </view>
          <view v-else-if="scanning || searched" class="ga-scan-status">
            <text class="ga-scan-status-title">{{ scanning ? '正在搜索附近的设备' : '暂未找到床垫' }}</text>
            <text class="ga-guide-text">{{ scanning ? '请让手机靠近床垫。' : '请确认手机蓝牙已打开，床垫已进入配网模式。' }}</text>
          </view>
          <view v-if="(scanning || searched) && debugTopDevices.length" class="ga-warn">
            <button class="ss-reset-button ga-diagnostics" @tap="showDiagnostics = !showDiagnostics">
              {{ showDiagnostics ? '收起搜索详情' : '查看搜索详情' }}
              <uni-icons :type="showDiagnostics ? 'up' : 'down'" size="14" color="#83582B" />
            </button>
            <view v-if="showDiagnostics">
              <text class="ga-warn-text">{{ scanEmptyText }}</text>
              <view v-for="item in debugTopDevices" :key="item.deviceId" class="ga-warn-row">
                {{ item.name || '未命名设备' }} · {{ shortId(item.deviceId) }} · {{ item.rssi }} dBm
              </view>
            </view>
          </view>
          <button class="ss-reset-button ga-search"
            hover-class="ga-search-pressed" :disabled="connecting" @tap="toggleScan">
            <uni-icons v-if="!connecting" :type="scanning ? 'closeempty' : 'search'" size="20" color="#246A54" />
            <text>{{ scanButtonText }}</text>
          </button>
        </view>

        <view v-else-if="phase === 'form'" class="ga-network">
          <view class="ga-section-head">
            <text class="ga-page-title">连接 Wi-Fi</text>
            <text class="ga-guide-text">选择家庭的 2.4 GHz 网络，让床垫保持在线。</text>
          </view>
          <view class="ga-device-strip">
            <view class="ga-list-icon"><uni-icons type="link" size="19" color="#246A54" /></view>
            <view class="ga-device-info">
              <text class="ga-device-name">{{ deviceName || '维森智能床垫' }}</text>
              <text class="ga-strip-status" :class="{ 'ga-meta-warn': connectionLost }">{{ connected ? '蓝牙已连接' : '蓝牙已断开' }}</text>
            </view>
            <button class="ss-reset-button ga-step-switch" :disabled="provisioning" @tap="backToScan">{{ connectionLost ? '重新连接' : '换一台' }}</button>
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
            <view class="ga-advanced">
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
            <view v-if="!verifiedSerial" class="ga-provision-step" :class="{ 'ga-provision-error': linkResult && !checkingLink }">
              <uni-icons type="info" size="17" color="#83582B" />
              <text>{{ linkResult || '正在核对设备编号…' }}</text>
            </view>
            <view v-if="provisionStepText" class="ga-provision-step" :class="{ 'ga-provision-error': !provisioning }">
              <uni-icons :type="provisioning ? 'loop' : 'info'" size="17" :color="provisioning ? '#246A54' : '#83582B'" />
              <text>{{ provisionStepText }}</text>
            </view>
            <button class="ss-reset-button ga-primary" hover-class="ga-primary-pressed"
              :loading="provisioning" :disabled="provisioning || checkingLink || !verifiedSerial || !form.ssid || !form.password" @tap="submitProvision">
              {{ provisioning ? '正在连接 Wi-Fi…' : '连接 Wi-Fi' }}
            </button>
          </view>
          <view class="ga-warn">
            <button class="ss-reset-button ga-diagnostics" :disabled="provisioning || checkingLink" @tap="checkLink">
              {{ checkingLink ? '正在检查蓝牙…' : '检查蓝牙连接' }}
            </button>
            <text v-if="verifiedSerial && linkResult" class="ga-warn-text">{{ linkResult }}</text>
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
            <!-- 2026-11-17 新建守护可选同绑主控（user rule：不强制，可后补） -->
            <view class="ga-create ga-hub-create">
              <view class="ga-device-input ga-create-field">
                <uni-easyinput v-model="newSubjectHub" placeholder="主控设备编号（可选）" :maxlength="64"
                  placeholder-style="color: #586E62; font-size: 14px;" :input-border="false"
                  :styles="inputStyles" :disabled="creating || confirming || hubBinding" primary-color="#246A54"
                  @confirm="createSubject" />
              </view>
              <!-- #ifndef H5 -->
              <button class="ss-reset-button ga-create-btn ga-hub-scan" :disabled="creating || confirming || hubBinding" @tap="scanHub('newHub')">
                <uni-icons type="scan" :size="18" color="#246A54" />
              </button>
              <!-- #endif -->
            </view>
            <button class="ss-reset-button ga-primary" hover-class="ga-primary-pressed"
              :disabled="confirming || hubBinding || creating || loadingSubjects || subjectsError || !selectedSubject" @tap="confirmSubject">
              {{ confirming ? '正在绑定…' : '完成添加' }}
            </button>
            <!-- 2026-11-17 409 就地引导（user rule：不 toast 了事）：绑完主控自动重试，走完完整流程 -->
            <view v-if="hubBlockVisible" class="ga-hub-block">
              <text class="ga-hub-label">绑定主控设备</text>
              <text class="ga-hub-hint">该守护对象还没有主控设备。输入或扫描主控设备编号，绑定后自动继续。</text>
              <view class="ga-create">
                <view class="ga-device-input ga-create-field">
                  <uni-easyinput v-model="hubSerial" placeholder="主控设备编号" :maxlength="64"
                    placeholder-style="color: #586E62; font-size: 15px;" :input-border="false"
                    :styles="inputStyles" :disabled="hubBinding" primary-color="#246A54"
                    @confirm="bindHubAndContinue" />
                </view>
                <!-- #ifndef H5 -->
                <button class="ss-reset-button ga-create-btn ga-hub-scan" :disabled="hubBinding" @tap="scanHub('bindHub')">
                  <uni-icons type="scan" :size="18" color="#246A54" />
                </button>
                <!-- #endif -->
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
  import {
    BLE_CMD, WeisensingFrameAssembler, buildFrame, buildSetWifiData, buildSetServerData,
    parseWifiAck, parseServerAck, validateProvisionForm, isWeisensingService,
    matchWeisensingAdvertisement, selectWeisensingChannels, settingsSerialCandidates,
  } from '@/sheep/guard/weisensing-ble';

  // 2026-11-17 weisensing BLE provisioning page (user rule: S/N-labeled mattress devices are
  // routed here from add.vue when bind echoes protocolType=weisensing). Three phases: scan &
  // connect -> Wi-Fi/server form -> subject pick (same APIs as add.vue's step-2 sheet).
  // BLE specifics: scan filters strictly — a device shows only if its advertised name
  // CONTAINS a 10-digit run (vendor's own mini-program extracts the SN the same way, so
  // the name may carry a prefix/suffix; pure-digit names like 1111008013 also match) OR
  // it advertises Service UUID
  // 0x00FF (firmware GATTS_SERVICE_UUID_TEST; FF01/FF02/FF03 are GATT characteristic UUIDs,
  // invisible in advertisement — validated after connect instead). serialNo match pins the
  // entry to top with a tag (10-digit SN extracted from the name, vendor rule); after connect, characteristics are discovered at runtime
  // (ff01 is write+notify — one bidirectional characteristic per firmware; ff02/capability
  // fallback); frames are chunked at 20
  // bytes unless Android MTU negotiation succeeds; notify fragments are reassembled and CRC
  // validated by WeisensingFrameAssembler before an ACK resolves a pending command.
  // The bind (member<->device) already happened in add.vue step-1; this page only sends
  // 0x88/0x89 and finishes subject<->device. No demo fallback: failures toast server/device
  // messages as-is.
  const ACK_TIMEOUT_MS = 10000;
  const DEFAULT_SERVER = { host: 'example.invalid', port: '8268' }; // 网关公网入口（NPS），本地联调可改 192.168.11.40:48092
  function promisify(fn, options) {
    return new Promise((resolve, reject) => {
      fn({ ...(options || {}), success: resolve, fail: reject });
    });
  }
  function sleep(ms) {
    return new Promise((resolve) => setTimeout(resolve, ms));
  }

  export default {
    data() {
      return {
        deviceId: '', deviceName: '', serialNo: '',
        phase: 'scan', searched: false, showAdvanced: false, showDiagnostics: false,
        bleReady: false, scanning: false, connecting: false, connectingDeviceId: '',
        rawSeen: {}, rawSeenCount: 0, rawMap: {}, rawBuffer: {},
        connected: false, connectionLost: false,
        deviceMap: {}, foundBuffer: {}, scanFlushTimer: null,
        bleDeviceId: '', writeChar: null, notifyChar: null, negotiatedMtu: 0, platform: '',
        assembler: new WeisensingFrameAssembler(), ackWaiters: [],
        form: { ssid: '', password: '', host: DEFAULT_SERVER.host, port: DEFAULT_SERVER.port },
        checkingLink: false, verifiedSerial: '', linkResult: '',
        focusField: '', provisioning: false, provisionStepText: '',
        subjects: [], selectedSubject: null, presetSubject: null, loadingSubjects: false, subjectsError: false,
        newSubjectName: '', creating: false, confirming: false,
        newSubjectHub: '', hubBlockVisible: false, hubSerial: '', hubBinding: false,
        inputStyles: { disableColor: '#F6F8F4', borderColor: '#DDE6DC', color: '#233B32' },
      };
    },
    computed: {
      steps() {
        return ['连接设备', '选择网络', '绑定对象'];
      },
      stepIndex() {
        return this.phase === 'scan' ? 0 : this.phase === 'form' ? 1 : 2;
      },
      sortedDevices() {
        // 「本机」（广播名提取的 SN = 页面 serialNo）置顶，其次 UUID 命中的「维森」，其余按信号强度
        return Object.values(this.deviceMap)
          .sort((a, b) => (b.target - a.target) || (b.vendor - a.vendor) || (b.rssi - a.rssi))
          .slice(0, 20);
      },
      scanButtonText() {
        if (this.connecting) return '连接中…';
        return this.scanning ? '停止搜索' : '开始搜索';
      },
      /** 排障文案：区分「周边零设备」（手机/权限/设备未广播）与「有设备但被规则过滤」。 */
      scanEmptyText() {
        if (this.scanning) {
          return this.rawSeenCount
            ? `正在搜索附近设备…（已发现周边 ${this.rawSeenCount} 台，均不匹配）`
            : '正在搜索附近设备…';
        }
        if (this.searched) {
          return this.rawSeenCount
            ? `未发现编号匹配的设备（周边共发现 ${this.rawSeenCount} 台蓝牙设备，无一匹配，请看调试日志中的广播名）`
            : '未发现周边蓝牙设备：请确认床垫已通电并长按电源键进入配网模式；安卓请打开系统定位开关并允许微信「附近的设备」权限。';
        }
        return '';
      },
      /** 排障：周边原始设备（含未匹配）按最新信号强度取前 10，贴近床垫时看谁登顶。 */
      debugTopDevices() {
        return Object.values(this.rawMap)
          .sort((a, b) => b.rssi - a.rssi)
          .slice(0, 10);
      },
    },
    onLoad(query) {
      this.deviceId = String(query.deviceId || '');
      this.deviceName = decodeURIComponent(query.deviceName || '');
      this.serialNo = decodeURIComponent(query.serialNo || '');
      // 2026-12-02 主控详情「绑定新子设备」：subjectId 预选守护对象（仍可改选）
      this.presetSubject = query.subjectId || null;
      try { this.platform = (uni.getSystemInfoSync() || {}).platform || ''; } catch (e) { /* ignore */ }
    },
    onUnload() {
      this.teardownBle();
    },
    methods: {
      signalLabel(rssi) {
        if (typeof rssi !== 'number' || rssi >= 0) return '';
        if (rssi >= -55) return '信号强';
        return rssi >= -70 ? '信号良好' : '信号较弱';
      },
      // ---------- step 1: scan & connect ----------
      async toggleScan() {
        if (this.connecting) return;
        if (this.scanning) { this.stopScan(); return; }
        try {
          if (!this.bleReady) {
            await promisify(uni.openBluetoothAdapter, {});
            this.bleReady = true;
            this.registerBleListeners();
          }
          this.deviceMap = {};
          this.foundBuffer = {};
          this.rawSeen = {};
          this.rawSeenCount = 0;
          this.rawMap = {};
          this.rawBuffer = {};
          // 先置 scanning：按钮立刻变为「停止搜索」且可点击（发现启动失败则回滚）
          this.scanning = true;
          try {
            await promisify(uni.startBluetoothDevicesDiscovery, { allowDuplicatesKey: true });
          } catch (e) {
            this.scanning = false;
            throw e;
          }
          this.searched = true;
        } catch (error) {
          // 2026-11-23 真机「openBluetoothAdapter:fail open fail」：先翻译成可行动的
          // 原因（手机蓝牙开关未开 / 微信蓝牙权限被拒——拒绝过弹窗后不再弹、只能
          // 去系统设置开），被拒时给「去设置」引导，其余情况透传原始 errMsg。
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
        }
      },
      stopScan() {
        if (this.scanFlushTimer) { clearTimeout(this.scanFlushTimer); this.scanFlushTimer = null; }
        this.foundBuffer = {};
        if (!this.scanning) return;
        this.scanning = false;
        uni.stopBluetoothDevicesDiscovery({ fail: () => {} });
      },
      onDeviceFound(res) {
        // allowDuplicatesKey 高频回调：先入缓冲，每 500ms 合并一次 deviceMap，
        // 避免 setData 风暴卡死渲染层；RSSI 用指数平滑缓解排序抖动。
        // 硬过滤（对齐厂商前端 2026-11-17）：广播名中包含 10 位连续数字（提取出
        // SN，纯数字名与带前后缀形态都兼容）或广播 Service UUID（0000ff00 /
        // 000000ff 两形式，固件 GATTS_SERVICE_UUID_TEST）任一命中才入列表，其余
        // 一律不显示；提取的 SN 与 serialNo 相等置顶标「本机」，UUID 命中标「维森」。
        // FF01/FF02/FF03 特征在广播里不可见，由连接后的特征发现（ff01/ff02 优先 +
        // 能力兑底）校验。
        for (const device of res.devices || []) {
          if (!device.deviceId) continue;
          // 2026-11-23 真机排障：每台首次发现的设备打一条原始广播数据（真机调试的
          // console 可见），配合 rawSeenCount 区分「零设备」与「被规则过滤」。
          if (!this.rawSeen[device.deviceId]) {
            this.rawSeen[device.deviceId] = true;
            this.rawSeenCount += 1;
            console.log('[ble-scan]', JSON.stringify({
              name: device.name || device.localName || '',
              deviceId: device.deviceId,
              uuids: device.advertisServiceUUIDs || [],
              // 2026-11-24 真机实测：iOS 上字段是大写 RSSI（小写 rssi 为 undefined，
              // 厂商 demo 用 dev.RSSI 并非笔误），两个字段都打便于对照
              rssi: device.rssi,
              RSSI: device.RSSI,
            }));
          }
          const name = String(device.name || device.localName || '').trim();
          // 2026-11-24 iOS 返回大写 RSSI、Android 小写 rssi，二者兼容（否则 iOS 上恒 -100，
          // RSSI 平滑与信号排序全部失效）
          const rssi = Number(device.rssi ?? device.RSSI) || -100;
          // 2026-11-24 排障 Top10：未匹配设备也记录最新信号（随 500ms 缓冲合并），
          // 手机贴近床垫时看谁登顶、拔电时看谁消失——差分定位床垫
          this.rawBuffer[device.deviceId] = {
            deviceId: device.deviceId,
            name: name || (this.rawMap[device.deviceId] && this.rawMap[device.deviceId].name) || '',
            rssi,
          };
          const match = matchWeisensingAdvertisement(device, this.serialNo);
          if (!match.matched) continue;
          const prev = this.foundBuffer[device.deviceId] || this.deviceMap[device.deviceId];
          const target = match.target || !!prev?.target;
          const vendor = match.vendor || !!prev?.vendor;
          this.foundBuffer[device.deviceId] = {
            deviceId: device.deviceId,
            name: name || (prev && prev.name) || '',
            target,
            vendor,
            rssi: prev ? Math.round(prev.rssi * 0.6 + rssi * 0.4) : rssi,
          };
        }
        if (!this.scanFlushTimer) {
          this.scanFlushTimer = setTimeout(() => {
            this.scanFlushTimer = null;
            if (!this.scanning) { this.foundBuffer = {}; this.rawBuffer = {}; return; }
            if (Object.keys(this.foundBuffer).length) {
              this.deviceMap = { ...this.deviceMap, ...this.foundBuffer };
              this.foundBuffer = {};
            }
            if (Object.keys(this.rawBuffer).length) {
              this.rawMap = { ...this.rawMap, ...this.rawBuffer };
              this.rawBuffer = {};
            }
          }, 500);
        }
      },
      async pickDevice(item) {
        if (this.connecting || !this.deviceMap[item.deviceId]) return;
        this.verifiedSerial = '';
        this.linkResult = '';
        this.assembler = new WeisensingFrameAssembler();
        this.connecting = true;
        this.connectingDeviceId = item.deviceId;
        try {
          this.stopScan();
          await Promise.race([
            promisify(uni.createBLEConnection, { deviceId: item.deviceId }),
            sleep(15000).then(() => { throw new Error('连接超时，请靠近设备重试'); }),
          ]);
          this.bleDeviceId = item.deviceId;
          this.connected = true;
          this.connectionLost = false;
          // 2026-11-23 MTU 协商必须在连接建立之后（setBLEMTU 对未连接设备必然失败，
          // 原先放在 createBLEConnection 之前等于永远走 catch，优化从不生效）；
          // iOS 无此 API，仅 Android 协商（与厂商 bleManager 一致）。
          try {
            if (this.platform === 'android') {
              const mtu = await promisify(uni.setBLEMTU, { deviceId: this.bleDeviceId, mtu: 256 });
              this.negotiatedMtu = Number(mtu.mtu) || 0;
            } else {
              this.negotiatedMtu = 0;
            }
          } catch (e) { this.negotiatedMtu = 0; }
          await this.discoverCharacteristics();
          if (!this.writeChar || !this.notifyChar) {
            throw new Error('设备特征不可用，请确认是维森床垫后重试');
          }
          await this.enableNotify();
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
      async discoverCharacteristics() {
        const { services = [] } = await promisify(uni.getBLEDeviceServices, { deviceId: this.bleDeviceId });
        const ordered = [...services].sort((a, b) => Number(isWeisensingService(b.uuid)) - Number(isWeisensingService(a.uuid)));
        for (const service of ordered) {
          const knownService = isWeisensingService(service.uuid);
          const { characteristics = [] } = await promisify(uni.getBLEDeviceCharacteristics, {
            deviceId: this.bleDeviceId, serviceId: service.uuid,
          });
          const channels = selectWeisensingChannels(service.uuid, characteristics);
          if (!channels || (!knownService && !channels.preferred)) continue;
          this.writeChar = channels.write;
          this.notifyChar = channels.notify;
          return;
        }
        throw new Error('找不到维森设备的写入和通知通道');
      },
      async checkLink() {
        if (!this.connected || this.checkingLink || this.provisioning) return;
        this.checkingLink = true;
        this.verifiedSerial = '';
        this.linkResult = '正在查询设备编号…';
        try {
          // 2026-11-25 对齐厂商 ws cmdGetSetting()：0x94 无 DATA（厂商 packFrame(0x94) 空 data；
          // 带 DATA 的 0x94 固件行为未知，配网门禁依赖此回包，必须与厂商逐字节一致）
          const serials = await this.sendAndWait(BLE_CMD.GET_SETTINGS, BLE_CMD.SETTINGS_ACK, [], settingsSerialCandidates);
          if (!this.connected) return;
          if (!serials.includes(this.serialNo.trim())) {
            this.linkResult = '蓝牙有回应，但设备编号与标签不符，请重新选择设备。';
            return;
          }
          this.verifiedSerial = this.serialNo.trim();
          this.linkResult = '蓝牙通信正常，设备编号已核对。';
        } catch (error) {
          if (this.connected) this.linkResult = error.message || '设备没有返回有效响应';
        } finally {
          this.checkingLink = false;
        }
      },
      async enableNotify() {
        await promisify(uni.notifyBLECharacteristicValueChange, {
          deviceId: this.bleDeviceId, serviceId: this.notifyChar.serviceId,
          characteristicId: this.notifyChar.characteristicId, state: true,
        });
        // value-change 监听在 registerBleListeners() 每个适配器周期只注册一次——
        // 此处每次重连再注册会累加（wx.on* 只增不替换）。
      },
      /** 每个 BLE 监听只注册一次并保留引用：wx.on* 是累加的，teardown 时必须用
       * 同一引用调用 off* 才能真正摘除（传新建闭包等于没摘；且文档明确「绑定监听
       * 不受适配器生命周期限制」，不摘会跨页面进出永久泄漏指向已销毁实例）。 */
      registerBleListeners() {
        this._onDeviceFound = (res) => this.onDeviceFound(res);
        this._onValueChanged = (res) => this.onValueChanged(res);
        this._onConnState = (res) => this.onConnectionStateChange(res);
        this._onAdapterState = (res) => {
          if (this.bleReady && !res.available) this.onAdapterLost();
        };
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
      onConnectionStateChange(res) {
        if (!this.connected || res.deviceId !== this.bleDeviceId || res.connected) return;
        this.connected = false;
        this.connectionLost = true;
        this.rejectAllWaiters(new Error('蓝牙连接已断开'));
        if (this.phase !== 'subject') {
          uni.showToast({ title: '蓝牙连接已断开，请重新连接', icon: 'none' });
          this.phase = 'scan';
          this.writeChar = this.notifyChar = null;
          this.bleDeviceId = '';
        }
      },
      onAdapterLost() {
        this.bleReady = false;
        this.scanning = false;
        this.connected = false;
        this.connectionLost = true;
        this.rejectAllWaiters(new Error('蓝牙已关闭'));
        this.phase = 'scan';
      },
      backToScan() {
        if (this.provisioning) return;
        this.teardownBle();
        this.phase = 'scan';
      },
      teardownBle() {
        this.stopScan();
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
        this.writeChar = this.notifyChar = null;
        this.rejectAllWaiters(new Error('页面已退出'));
      },
      // ---------- step 2: send 0x88 / 0x89 ----------
      async submitProvision() {
        if (this.provisioning || this.checkingLink || !this.verifiedSerial) return;
        const error = validateProvisionForm(this.form);
        if (error) { uni.showToast({ title: error, icon: 'none' }); return; }
        if (!this.connected || !this.writeChar || !this.notifyChar) {
          uni.showToast({ title: '蓝牙未连接，请重新连接设备', icon: 'none' });
          this.phase = 'scan';
          return;
        }
        this.provisioning = true;
        this.provisionStepText = '';
        try {
          // 0x88 Wi-Fi, then 0x89 server — each waits for its ACK frame (device echoes the
          // applied values; receiving the ACK itself means the device accepted the setting).
          this.provisionStepText = '正在设置 WiFi…';
          const wifi = await this.sendAndWait(BLE_CMD.SET_WIFI, BLE_CMD.WIFI_ACK,
            buildSetWifiData(this.form.ssid.trim(), this.form.password), parseWifiAck);
          if (wifi.ssid !== this.form.ssid.trim() || wifi.password !== this.form.password) {
            throw new Error('设备回复的 WiFi 设置与提交值不一致');
          }
          this.provisionStepText = '正在设置服务器…';
          const server = await this.sendAndWait(BLE_CMD.SET_SERVER, BLE_CMD.SERVER_ACK,
            buildSetServerData(this.form.host.trim(), Number(this.form.port)), parseServerAck);
          if (!server || server.host !== this.form.host.trim() || server.port !== Number(this.form.port)) {
            throw new Error('设备回复的服务器设置与提交值不一致');
          }
          this.provisionStepText = '';
          uni.showToast({ title: '配置成功', icon: 'success' });
          // Keep the BLE link a moment so the device can apply settings, then clean up.
          this.teardownBle();
          this.phase = 'subject';
          if (server && server.host) {
            uni.showToast({ title: `设备将连接 ${server.host}:${server.port}`, icon: 'none', duration: 2500 });
          }
          this.newSubjectName = '我的守护';
          this.newSubjectHub = '';
          this.hubBlockVisible = false;
          this.hubSerial = '';
          this.loadSubjects();
        } catch (e) {
          this.provisionStepText = '';
          this.bleFailToast(e, '配置失败');
        } finally {
          this.provisioning = false;
        }
      },
      /** Send one framed command and wait for the matching ACK (timeout + CRC handled). */
      async sendAndWait(cmd, ackCmd, data, parse) {
        const waiter = this.waitAck(ackCmd);
        try {
          // Attach rejection handling before writing so a disconnect cannot leave an unhandled waiter.
          const [ackData] = await Promise.all([waiter.promise, this.writeFrame(buildFrame(cmd, data))]);
          return parse ? parse(ackData) : ackData;
        } finally {
          this.removeWaiter(waiter.entry);
          clearTimeout(waiter.timer);
        }
      },
      waitAck(ackCmd) {
        let entry;
        const promise = new Promise((resolve, reject) => {
          entry = { cmd: ackCmd, resolve, reject };
          this.ackWaiters.push(entry);
        });
        const timer = setTimeout(() => {
          if (this.removeWaiter(entry)) entry.reject(new Error('设备响应超时，请重试'));
        }, ACK_TIMEOUT_MS);
        return { entry, timer, promise };
      },
      removeWaiter(entry) {
        const index = this.ackWaiters.indexOf(entry);
        if (index >= 0) { this.ackWaiters.splice(index, 1); return true; }
        return false;
      },
      rejectAllWaiters(error) {
        for (const entry of this.ackWaiters.splice(0)) entry.reject(error);
      },
      /** 整帧单次写入（2026-11-25 对齐厂商 ws 工程 utils/bleManager.write：无 20B 分包、
       * 无包间延时——iOS 由系统分片，Android 已协商 MTU 256；真机验证由 ws 方案背书）。 */
      async writeFrame(frame) {
        await promisify(uni.writeBLECharacteristicValue, {
          deviceId: this.bleDeviceId,
          serviceId: this.writeChar.serviceId,
          characteristicId: this.writeChar.characteristicId,
          value: frame.buffer.slice(frame.byteOffset, frame.byteOffset + frame.byteLength),
          writeType: this.writeChar.writeType,
        });
      },
      onValueChanged(res) {
        if (!this.notifyChar || res.deviceId !== this.bleDeviceId
          || res.serviceId?.toLowerCase() !== this.notifyChar.serviceId.toLowerCase()
          || res.characteristicId?.toLowerCase() !== this.notifyChar.characteristicId.toLowerCase()) return;
        const frames = this.assembler.feed(new Uint8Array(res.value));
        for (const frame of frames) {
          const waiter = this.ackWaiters.find((w) => w.cmd === frame.cmd);
          if (waiter && this.removeWaiter(waiter)) waiter.resolve(frame.data);
        }
      },
      // ---------- step 3: subject bind (same contracts as add.vue) ----------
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
        // 2026-11-17 可选同绑主控：S/N: 前缀剥离与 add.vue step-1 同规则（真实序列号不含 '/'）。
        const hub = String(this.newSubjectHub || '').trim().replace(/^s\/n\s*[:：]?\s*/i, '');
        this.creating = true;
        try {
          const created = await DeviceApi.createSubject(name);
          this.newSubjectName = '';
          // 主控绑定失败不回滚守护对象（user rule：可后补）：提示区分两步结果。
          if (hub && created && created.subjectId) {
            try {
              await DeviceApi.bindSubjectHub(created.subjectId, hub);
              this.newSubjectHub = '';
            }
            catch (error) {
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
      scanHub(target) {
        if (this.hubBinding) return;
        if (typeof uni.scanCode !== 'function') {
          uni.showToast({ title: '请手动输入主控设备编号', icon: 'none' });
          return;
        }
        uni.scanCode({
          scanType: ['qrCode', 'barCode'],
          success: (res) => {
            const text = String(res.result || '').trim();
            if (!text || text.length > 64) {
              uni.showToast({ title: '未识别到设备编号，请手动输入', icon: 'none' });
              return;
            }
            if (target === 'bindHub') this.hubSerial = text;
            else this.newSubjectHub = text;
          },
          fail: (error) => {
            if (!/cancel/i.test(error?.errMsg || '')) {
              uni.showToast({ title: '扫码未成功，请手动输入', icon: 'none' });
            }
          },
        });
      },
      async confirmSubject() {
        if (this.confirming || this.creating || this.loadingSubjects || this.subjectsError ||
            !this.selectedSubject || !this.deviceId) return;
        this.confirming = true;
        let needsHub = false;
        // Reuse the serial already entered; retry device binding once after the hub is bound.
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
          // Keep the attempted serial for correction; never ask for the same ID again on success.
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
          // 绑完自动重试，走完完整流程（收尾与收起由 confirmSubject 处理）。
          await this.confirmSubject();
        } catch (error) {
          uni.showToast({ title: error.message || '主控绑定失败', icon: 'none' });
        } finally {
          this.hubBinding = false;
        }
      },
      // ---------- misc ----------
      /** wifi-picker 组件选中回调：回填 SSID（扫描/过滤/排序/弹层都在组件里） */
      onCurrentWifi(item) {
        if (!this.provisioning && !this.form.ssid) this.form.ssid = item.SSID;
      },
      onWifiPicked(item) {
        this.form.ssid = item.SSID;
      },
      /** openBluetoothAdapter 失败原因诊断（微信小程序）：区分手机蓝牙开关未开
       * 与微信 App 蓝牙权限被拒，返回 { hint, openSettings }，尽力而为不抛错。 */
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
    },
  };
</script>
<style lang="scss" scoped>
  @import '@/sheep/guard/styles/ble-provision.scss';
</style>
