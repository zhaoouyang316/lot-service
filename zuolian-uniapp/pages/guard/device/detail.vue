<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{ color: '#F6F7F3' }" title="设备详情">
    <view class="guard-page">
      <view class="gd-content" v-if="device">
        <!-- 云帆跌倒雷达 · 健康卡风格（2026-11-25 设计 A，仅云帆分支，其他设备走 v-else 原布局）：
             ① hero 状态卡（3 秒结论，状态色随告警）② 活动量主指标卡（固定量程波形+静息带）
             ③ 状态胶囊行 ④ 操作列表 ⑤ 紧凑设备信息。无段标题、无 tags——信息自明。 -->
        <template v-if="device.isYunfan">
          <view class="hc-hero" :class="'hc-hero-' + heroLevel">
            <view class="hc-hero-top">
              <view class="hc-hero-dot" :class="{ 'hc-hero-dot-off': !device.online }" />
              <text class="hc-hero-device">{{ device.online ? '在线' : '离线' }} · {{ device.subject }}的{{ device.name }}</text>
            </view>
            <view class="hc-hero-main">
              <uni-icons :type="heroLevel === 'safe' ? 'checkmarkempty' : 'notification'" :size="26" :color="heroIconColor" />
              <text class="hc-hero-title">{{ heroTitle }}</text>
            </view>
            <text class="hc-hero-sub">最近上报 {{ device.updated }}{{ device.updatedAt ? ' · ' + reportAge : '' }}{{ device.online ? '' : ' · 显示最近一次记录' }}</text>
          </view>

          <view class="hc-card">
            <view class="hc-metric-head">
              <text class="hc-metric-label">活动量</text>
              <text class="hc-metric-scale">0~100</text>
            </view>
            <view class="hc-metric-value-row">
              <text class="hc-metric-value" :class="activityLevelClass">{{ device.activity === null || device.activity === undefined ? '—' : device.activity }}</text>
            </view>
            <s-guard-ecg class="hc-metric-ecg" :value="device.activity" :height="64" :animate="Boolean(device.online)" :reset-key="device.id" :scale-max="100" :rest-band="20" />
            <view class="hc-metric-legend"><view class="hc-legend-band" /><text>静息区 · 无人在动时波形回落此带</text></view>
          </view>

          <view class="hc-card">
            <view class="hc-chips">
              <view class="hc-chip">
                <uni-icons type="person" :size="15" color="#60836D" /><text class="hc-chip-label">存在</text>
                <text class="hc-chip-value">{{ presenceText }}</text>
              </view>
              <view class="hc-chip">
                <uni-icons type="fire" :size="15" color="#60836D" /><text class="hc-chip-label">运动</text>
                <text class="hc-chip-value">{{ motionText }}</text>
              </view>
              <view class="hc-chip">
                <uni-icons type="heart-filled" :size="15" color="#60836D" /><text class="hc-chip-label">心跳</text>
                <text class="hc-chip-value" :class="{ 'gd-yun-bad': heartBad }">{{ heartText }}</text>
              </view>
              <view class="hc-chip" :class="heroLevel === 'danger' ? 'hc-chip-danger' : (heroLevel === 'warn' ? 'hc-chip-warn' : '')">
                <uni-icons :type="heroLevel === 'safe' ? 'checkmarkempty' : 'notification'" :size="15" :color="heroLevel === 'safe' ? '#246A54' : '#B03A2E'" />
                <text class="hc-chip-label">安全</text>
                <text class="hc-chip-value">{{ alertText || (heartBad ? '心跳异常' : '安全') }}</text>
              </view>
            </view>
            <text v-if="device.fallPosition && device.fallPosition.x !== undefined" class="hc-position">跌倒位置 x={{ device.fallPosition.x }}, y={{ device.fallPosition.y }}</text>
          </view>

          <view class="hc-card hc-actions">
            <!-- 更换 WiFi（2026-11-26 user rule）：BLE 配网页 replace 模式，重连同款 Beken 协议 -->
            <button class="ss-reset-button hc-action" @tap="go('device/ble-yunfan', { deviceId: device.id, mode: 'replace', deviceName: device.name })">
              <view class="hc-action-icon"><uni-icons type="loop" :size="20" color="#246A54" /></view>
              <view class="hc-action-copy"><text class="hc-action-title">更换 WiFi</text><text class="hc-action-sub">设备换网 · 重新蓝牙配网</text></view>
              <uni-icons type="right" :size="15" color="#8B9890" />
            </button>
            <button class="ss-reset-button hc-action" @tap="go('device/alerts')">
              <view class="hc-action-icon hc-action-icon-alert"><uni-icons type="notification" :size="20" color="#B07A2E" /></view>
              <view class="hc-action-copy"><text class="hc-action-title">跌倒告警记录</text><text class="hc-action-sub">历史告警与处理状态</text></view>
              <uni-icons type="right" :size="15" color="#8B9890" />
            </button>
            <button class="ss-reset-button hc-action" @tap="go('im/list')">
              <view class="hc-action-icon"><uni-icons type="chat" :size="20" color="#246A54" /></view>
              <view class="hc-action-copy"><text class="hc-action-title">给家人留言</text><text class="hc-action-sub">文字与语音留言</text></view>
              <uni-icons type="right" :size="15" color="#8B9890" />
            </button>
            <button class="ss-reset-button hc-action" @tap="go('device/settings', { id: device.id, name: device.name, room: device.room })">
              <view class="hc-action-icon"><uni-icons type="gear" :size="20" color="#246A54" /></view>
              <view class="hc-action-copy"><text class="hc-action-title">设备设置</text><text class="hc-action-sub">名称 · 房间 · 共享</text></view>
              <uni-icons type="right" :size="15" color="#8B9890" />
            </button>
          </view>

          <view class="hc-info">
            <view class="hc-info-row"><text class="hc-info-label">设备编号</text><text class="hc-info-value">{{ device.id }}</text></view>
            <view class="hc-info-row"><text class="hc-info-label">守护对象</text><text class="hc-info-value">{{ device.subject }}</text></view>
            <view class="hc-info-row"><text class="hc-info-label">设备类型</text><text class="hc-info-value">{{ device.room }} · {{ device.connection }}</text></view>
            <view class="hc-info-row"><text class="hc-info-label">设备厂商</text><text class="hc-info-value">{{ device.vendor }}</text></view>
          </view>
        </template>
        <template v-else>
        <view class="gd-panel gd-overview">
          <uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="20px">
            <view class="gd-device-heading">
              <view class="gd-device-icon"><image :src="'/static/guard/icons/' + device.icon + '.png'" mode="aspectFit" /></view>
              <view class="gd-device-identity"><text class="gd-device-name">{{ device.name }}</text><text class="gd-device-location">{{ device.subject }} · {{ device.room }}</text></view>
              <view class="gd-status" :class="{ 'gd-status-offline': !device.online }"><view class="gd-status-dot" /><text>{{ device.stateText || (device.online ? '在线' : '离线') }}</text></view>
            </view>
            <view class="gd-tags">
              <view class="gd-tag"><uni-tag :text="device.vendor" customStyle="background:#EAF2EC;color:#3F725D;border:none;border-radius:6px;padding:4px 8px;font-size:12px;line-height:18px;" /></view>
              <view class="gd-tag"><uni-tag :text="device.source" customStyle="background:#F2F4F1;color:#6D7D74;border:none;border-radius:6px;padding:4px 8px;font-size:12px;line-height:18px;" /></view>
              <view class="gd-tag"><uni-tag :text="device.topology" customStyle="background:#F2F4F1;color:#6D7D74;border:none;border-radius:6px;padding:4px 8px;font-size:12px;line-height:18px;" /></view>
            </view>
          </uni-card>
        </view>

        <view class="gd-section-heading"><text class="gd-section-title">{{ sectionTitle }}</text><view class="gd-updated"><uni-icons type="refreshempty" :size="13" color="#7A8980" /><text>{{ device.updated }} 上报</text></view></view>
        <view class="gd-panel">
          <uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="20px">
            <!-- 云帆分支已上移到页面顶部分流（健康卡风格）；此卡仅服务非云帆设备 -->
            <template v-if="hasVitals">
              <view v-if="!device.online" class="gd-stale"><uni-icons type="info" :size="15" color="#8C704D" /><text>当前为最近一次记录，请核对上报时间</text></view>
              <view class="gd-vitals">
                <view class="gd-vital" v-for="m in metrics.slice(0, 2)" :key="m.name">
                  <view class="gd-vital-label"><uni-icons :type="m.name === '心率' ? 'heart' : 'sound'" :size="17" color="#60836D" /><text>{{ m.name === '呼吸' ? '呼吸频率' : m.name }}</text></view>
                  <view class="gd-value-row"><text class="gd-value">{{ m.value === null ? '—' : m.value }}</text><text class="gd-unit">{{ m.unit }}</text></view>
                  <s-guard-ecg class="gd-vital-ecg" :value="m.value" />
                </view>
              </view>
              <view class="gd-movement"><view class="gd-movement-label"><uni-icons type="person" :size="17" color="#7A8980" /><text>体动</text></view><text class="gd-movement-value">{{ device.movement === null ? '—' : device.movement }}<text class="gd-unit"> {{apiMode?'原始值':'次'}}</text></text></view>
              <s-guard-ecg class="gd-movement-ecg" :value="device.movement" />
              <!-- 2026-12-02 维森体征扩展（用户规则：该展示的都展示）：在离床 · 体温 · 尿湿（0x04/0x07 上报，枚举前端翻译） -->
              <view v-if="device.isWeisensing" class="gd-ws-grid">
                <view class="gd-ws-cell"><text class="gd-ws-label">在离床</text><text class="gd-ws-value" :class="{ 'gd-ws-bad': device.isBed === 2 }">{{ bedText }}</text></view>
                <view class="gd-ws-cell"><text class="gd-ws-label">体温</text><text class="gd-ws-value">{{ device.temperature === null || device.temperature === undefined ? '—' : device.temperature + '°C' }}</text></view>
                <view class="gd-ws-cell"><text class="gd-ws-label">尿湿</text><text class="gd-ws-value" :class="{ 'gd-ws-bad': device.liquid > 0 }">{{ liquidText }}</text></view>
              </view>
            </template>
            <view v-else class="gd-state-summary"><uni-icons :type="device.online ? 'checkmarkempty' : 'info'" :size="24" :color="device.online ? '#507660' : '#8C9690'" /><view><text class="gd-state-title">{{ device.online ? '设备已连接' : '设备已离线' }}</text><text class="gd-state-description">{{ device.isWeisensing ? '等待设备上报体征数据' : '该设备不提供心率、呼吸等体征指标' }}</text></view></view>
          </uni-card>
        </view>

        <view class="gd-section-heading"><text class="gd-section-title">常用操作</text></view>
        <view class="gd-panel">
          <uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="18px">
            <template v-if="device.quick">
              <button class="ss-reset-button gd-primary" @tap="go('device/quick-check', { id: device.id })"><uni-icons type="scan" :size="22" color="#FFFFFF" /><text class="gd-primary-label">开始一次快检</text><uni-icons type="right" :size="16" color="#D7E7DC" /></button>
              <button class="ss-reset-button gd-history" @tap="go('device/history', { id: device.id })"><view class="gd-history-label"><uni-icons type="list" :size="19" color="#60836D" /><text>检测记录</text></view><view class="gd-history-more"><text>查看历史报告</text><uni-icons type="right" :size="14" color="#8B9890" /></view></button>
            </template>
            <!-- 2026-12-02 维森设备不展示快检不支持提示（用户规则：维森无快检语义，提示属噪音） -->
            <view v-else-if="!device.isWeisensing" class="gd-unsupported"><uni-icons type="info" :size="18" color="#7A8980" /><text>此设备不支持快检</text></view>
            <button v-if="device.gatewayId" class="ss-reset-button gd-history" @tap="go('device/detail', { id: device.gatewayId })"><view class="gd-history-label"><uni-icons type="link" :size="19" color="#60836D" /><text>所属网关</text></view><uni-icons type="right" :size="14" color="#8B9890" /></button>
            <!-- 云帆：跌倒告警记录入口（设计 03 §4，2026-11-24 拍板一期上；guard_fall_alert app 接口阶段6已实现） -->
            <button v-if="device.isYunfan" class="ss-reset-button gd-history" @tap="go('device/alerts')"><view class="gd-history-label"><uni-icons type="notification" :size="19" color="#60836D" /><text>跌倒告警记录</text></view><view class="gd-history-more"><text>历史告警与处理</text><uni-icons type="right" :size="14" color="#8B9890" /></view></button>
            <!-- 2026-12-02 维森：更换 WiFi 入口（BLE 配网页 replace 模式，只发 0x88 不动服务器配置） -->
            <button v-if="device.protocolType === 'weisensing'" class="ss-reset-button gd-history" @tap="go('device/ble-provision-ws', { deviceId: device.id, mode: 'replace', deviceName: device.name, serialNo: device.serial })"><view class="gd-history-label"><uni-icons type="loop" :size="19" color="#60836D" /><text>更换 WiFi</text></view><view class="gd-history-more"><text>设备换网 · 重新蓝牙配网</text><uni-icons type="right" :size="14" color="#8B9890" /></view></button>
            <!-- 2026-12-02 留言分流（用户规则）：子设备→跳主控详情；主控→直开影子会话（聊天/语音/图片） -->
            <button class="ss-reset-button gd-history" @tap="openMessage"><view class="gd-history-label"><uni-icons type="chat" :size="19" color="#60836D" /><text>{{ device.isHub ? '聊天留言' : '留言' }}</text></view><view class="gd-history-more"><text>{{ device.isHub ? '文字 · 语音 · 图片' : '前往主控设备' }}</text><uni-icons type="right" :size="14" color="#8B9890" /></view></button>
            <!-- 2026-11-23 欠账四项 demo：设备设置原型页（纯跳转，不改动既有逻辑） -->
            <button class="ss-reset-button gd-history" @tap="go('device/settings', { id: device.id, name: device.name, room: device.room })"><view class="gd-history-label"><uni-icons type="gear" :size="19" color="#60836D" /><text>设备设置</text></view><view class="gd-history-more"><text>名称 · 房间 · 共享</text><uni-icons type="right" :size="14" color="#8B9890" /></view></button>
          </uni-card>
        </view>

        <!-- 2026-12-02 主控详情：子设备管理（用户规则：主控里可解绑子设备、绑定新子设备） -->
        <template v-if="device.isHub">
          <view class="gd-section-heading"><text class="gd-section-title">子设备</text><text class="gd-muted">{{ hubSubDevices.length }} 台</text></view>
          <view class="gd-panel">
            <uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="18px">
              <view v-if="hubSubLoading" class="gd-ws-state">正在读取子设备…</view>
              <view v-else-if="hubSubError" class="gd-ws-state"><text>{{ hubSubError }}</text><button class="ss-reset-button gd-ws-retry" @tap="loadHubSubDevices">重试</button></view>
              <template v-else>
                <view v-for="sub in hubSubDevices" :key="sub.deviceId" class="gd-sub-row">
                  <view class="gd-sub-copy" @tap="go('device/detail', { id: sub.deviceId })">
                    <text class="gd-sub-name">{{ sub.name }}</text>
                    <text class="gd-sub-meta">{{ sub.serialNo || sub.deviceId }} · {{ sub.state === 1 ? '在线' : '离线' }}</text>
                  </view>
                  <button class="ss-reset-button gd-sub-unbind" @tap="unbindSub(sub)">解绑</button>
                </view>
                <view v-if="!hubSubDevices.length" class="gd-ws-state">暂无子设备，可点击下方绑定</view>
                <button class="ss-reset-button gd-history" @tap="go('device/add', hubSubjectId ? { subjectId: hubSubjectId } : {})"><view class="gd-history-label"><uni-icons type="plusempty" :size="19" color="#60836D" /><text>绑定新子设备</text></view><view class="gd-history-more"><text>扫码或输入设备编号</text><uni-icons type="right" :size="14" color="#8B9890" /></view></button>
              </template>
            </uni-card>
          </view>
        </template>

        <template v-if="children.length">
          <view class="gd-section-heading"><text class="gd-section-title">网关子设备</text><text class="gd-muted">{{ children.length }} 台</text></view>
          <view class="gd-panel"><uni-list :border="false"><uni-list-item v-for="child in children" :key="child.id" :title="child.name" :rightText="child.online ? '在线' : '离线'" :clickable="true" :showArrow="true" @click="go('device/detail', { id: child.id })" /></uni-list></view>
        </template>

        <view class="gd-section-heading"><text class="gd-section-title">设备信息</text></view>
        <view class="gd-panel gd-info-panel">
          <uni-list :border="false">
            <uni-list-item title="设备 ID" :rightText="device.id" />
            <uni-list-item title="守护对象" :rightText="device.subject" />
            <uni-list-item title="设备类型" :rightText="device.room" />
            <uni-list-item title="接入方式" :rightText="device.connection" />
            <uni-list-item title="设备厂商" :rightText="device.vendor" />
          </uni-list>
        </view>
        </template>
        <text class="gd-preview-note">{{apiMode?streamState||'正在等待设备实时推送':'页面数据为设计样例，设备实时接口尚未接入。'}}</text>
      </view>
      <view v-else class="g-empty">{{loading?'正在读取设备…':error||'设备不存在或不可访问'}}</view>
    </view>
  </s-layout>
</template>

<script>
  import { demoDevices, findDevice, goGuard } from '@/sheep/guard/demo';
  import { subscribeDevice as subscribeWebSocketDevice } from '@/sheep/guard/realtime';
  import { subscribeDevice as subscribeMqttDevice } from '@/sheep/guard/mqtt-realtime';
  // Realtime transport switch: true = MQTT direct link (wss -> APISIX /guard-mqtt/* -> EMQX,
  // topic guard/realtime/v1/{deviceId}); otherwise the internal guard WebSocket. Same
  // subscribe contract, so applyRealtime and the call site stay unchanged.
  const subscribeDevice = import.meta.env.SHOPRO_GUARD_REALTIME_MQTT === 'true' ? subscribeMqttDevice : subscribeWebSocketDevice;
  import { formatDeviceTime, relativeDeviceTime } from '@/sheep/guard/devices';
  import { deviceApiEnabled, DeviceApi, mapDevice, yunfanPresenceText, yunfanAlertText, yunfanAlertLevel } from '@/sheep/guard/devices';
  export default {
    data() { return { device: null, deviceId:'', apiMode:deviceApiEnabled, loading:false,error:'',pollTimer:null,pageVisible:false,stopRealtime:null,streamState:'',hubSubDevices:[],hubSubLoading:false,hubSubError:'',hubSubjectId:null }; },
    onLoad(q) { this.deviceId=q.id; if(!this.apiMode)this.device = findDevice(q.id); },
    onShow(){this.pageVisible=true;if(this.apiMode)this.load(true);},
    onHide(){this.pageVisible=false;clearTimeout(this.pollTimer);if(this.stopRealtime)this.stopRealtime();this.stopRealtime=null;},
    onUnload(){this.pageVisible=false;clearTimeout(this.pollTimer);if(this.stopRealtime)this.stopRealtime();this.stopRealtime=null;},
    computed: {
      sectionTitle() { return this.device && this.device.isYunfan ? '实时监测' : (this.hasVitals ? '最近体征' : '设备状态'); },
      presenceText() { return yunfanPresenceText(this.device); },
      motionText() { const v = this.device?.motion; return v === 2 ? '活跃' : v === 1 ? '静止' : v === 0 ? '无' : '—'; },
      heartText() { const v = this.device?.heartOk; return v === 1 ? '正常' : v === 0 ? '异常' : '—'; },
      // ---------- 健康卡 hero（设计 A）：3 秒结论 ----------
      heroLevel() {
        const level = yunfanAlertLevel(this.device);
        if (level === 'fall' || level === 'help') return 'danger';
        if (level === 'resident' || this.heartBad) return 'warn';
        return 'safe';
      },
      heroTitle() {
        const alert = yunfanAlertText(this.device);
        if (alert) return alert;
        if (this.heartBad) return '心跳异常';
        return '一切正常';
      },
      heroIconColor() {
        if (this.heroLevel === 'danger') return '#B03A2E';
        if (this.heroLevel === 'warn') return '#B07A2E';
        return '#246A54';
      },
      reportAge() { return this.device?.updatedAt ? relativeDeviceTime(this.device.updatedAt) : ''; },
      // 活动量数值分档（设计 03 §7 增强 3）：0/无数据灰、1~50 活跃绿、50+ 剧烈橙
      activityLevelClass() {
        const v = Number(this.device?.activity);
        if (!Number.isFinite(v) || v <= 0) return 'gd-activity-idle';
        if (v > 50) return 'gd-activity-high';
        return 'gd-activity-active';
      },
      heartBad() { return Number(this.device?.heartOk) === 0; },
      alertLevel() { return yunfanAlertLevel(this.device); },
      alertText() { return yunfanAlertText(this.device); },
      hasVitals() {
        if (!this.device) return false;
        if ([this.device.heart, this.device.breath, this.device.movement].some(value => value !== null && value !== undefined)) return true;
        // 2026-12-02 维森：离床时心率/呼吸可为空，但在离床/体温/尿湿仍有展示价值
        return this.device.isWeisensing && [this.device.isBed, this.device.temperature, this.device.liquid].some(value => value !== null && value !== undefined);
      },
      // 维森枚举翻译（协议 V2.5：isBed 0离床/1在床/2在床异常/3离床识别中；liquid 0无/1轻微/2严重）
      bedText() { const v = this.device?.isBed; return v === 1 ? '在床' : v === 0 ? '离床' : v === 2 ? '在床异常' : v === 3 ? '离床识别中' : '—'; },
      liquidText() { const v = this.device?.liquid; return v === 0 ? '无' : v === 1 ? '轻微' : v === 2 ? '严重' : '—'; },
      metrics() { return this.device ? [{ name: '心率', value: this.device.heart, unit: '次/分' }, { name: '呼吸', value: this.device.breath, unit: '次/分' }, { name: '体动', value: this.device.movement, unit: '次' }] : []; },
      children() { return this.device && !this.apiMode ? demoDevices.filter(d => d.gatewayId === this.device.id) : []; },
    },
    methods: {
      go: goGuard,
      applyRealtime(event){
        if(!this.pageVisible||!this.device)return;
        if(this.device.isYunfan){
          if(event?.message?.type==='alarm'){this.applyYunfanAlarmFrame(event);return;}
          this.applyYunfanRealtime(event);return;
        }
        if(this.device.isWeisensing){this.applyWeisensingRealtime(event);return;}
        const payload=event.message?.payload;
        if(!payload||typeof payload!=='object'||Array.isArray(payload))return;
        const patch={};
        for(const [field,target] of Object.entries({heartRate:'heart',breathRate:'breath',bodyMontion:'movement',progress:'progress'}))
          if(typeof payload[field]==='number'&&Number.isFinite(payload[field]))patch[target]=payload[field];
        if(!Object.keys(patch).length)return;
        const metrics={...(this.device.metrics||{})};
        for(const [field,target] of Object.entries({heartRate:'heart',breathRate:'breath',bodyMontion:'movement',progress:'progress'}))
          if(Object.prototype.hasOwnProperty.call(patch,target))metrics[field]={value:patch[target],observedAt:event.receivedAt};
        this.device={...this.device,...patch,metrics,updated:formatDeviceTime(event.receivedAt)};
      },
      // 维森实时帧（2026-12-02）：message 顶层字段（非中物云 payload 包装），type=signs/onbed/alarm/heartbeat。
      // signs（0x04）：number/isBed/heartRate/breathRate/bodyMontion/liquid/temperature；onbed（0x07）：isBed；
      // alarm：toast 提醒（字段已随 signs 更新）；heartbeat（0x02）：仅刷新上报时间（离床无体征时保持新鲜度）。
      applyWeisensingRealtime(event){
        const message=event?.message;
        if(!message||typeof message!=='object'||Array.isArray(message))return;
        const receivedAt=Number(event.receivedAt)||Date.now();
        if(message.type==='alarm'){
          const copies={SOS:'收到 SOS 求救警报，请及时查看',CALL:'设备发起呼叫，请及时查看',LIQUID:'检测到尿湿事件，请及时处理',BED_ABNORMAL:'在床体征异常，请及时查看',OFF_BED:'守护对象已离床',ON_BED:'守护对象已回床'};
          uni.showToast({title:copies[message.alarmType]||'收到设备告警',icon:'none',duration:3000});
          return;
        }
        if(message.type==='heartbeat'){
          this.device={...this.device,updated:formatDeviceTime(receivedAt)};
          return;
        }
        const patch={};const metrics={...(this.device.metrics||{})};
        for(const [field,target] of Object.entries({heartRate:'heart',breathRate:'breath',bodyMontion:'movement'}))
          if(typeof message[field]==='number'&&Number.isFinite(message[field])){patch[target]=message[field];metrics[field]={value:message[field],observedAt:receivedAt};}
        for(const field of ['isBed','liquid','temperature'])
          if(typeof message[field]==='number'&&Number.isFinite(message[field])){patch[field]=message[field];metrics[field]={value:message[field],observedAt:receivedAt};}
        if(!Object.keys(patch).length)return;
        this.device={...this.device,...patch,metrics,updated:formatDeviceTime(receivedAt)};
      },
      // 云帆告警帧（2026-11-24 三源）：toast 提醒 + 字段合入（安全胶囊/横幅随字段联动）；
      // alarm 帧属性字段在 message 顶层，包装成 params 复用合并逻辑。
      applyYunfanAlarmFrame(event){
        const message=event?.message||{};
        const alertType=message.alertType||'FALL';
        const copies={FALL:'检测到跌倒，请及时查看',HEARTBEAT:'设备心跳异常，请检查设备状态',HELP:'老人发起语音呼救，请及时回应'};
        uni.showToast({title:copies[alertType]||'收到设备告警',icon:'none',duration:3000});
        this.applyYunfanRealtime({...event,message:{params:message}});
      },
      // 云帆实时帧（设计 00 §3）：message.params（值字符串→数字），事件驱动只更新本帧字段
      applyYunfanRealtime(event){
        const params=event?.message?.params;
        if(!params||typeof params!=='object'||Array.isArray(params))return;
        const fields=['movementSigns','online','heartBeat','someoneExists','motionStatus','fallStatus','residentStatus','askForHelp'];
        const metrics={...(this.device.metrics||{})};
        const receivedAt=Number(event.receivedAt)||Date.now();
        let touched=false;
        const next={...this.device,metrics};
        for(const field of fields){
          if(params[field]===undefined||params[field]===null)continue;
          const value=Number(params[field]);
          if(!Number.isFinite(value))continue;
          const currentAt=Number(metrics[field]?.observedAt)||0;
          if(currentAt&&receivedAt<=currentAt)continue;
          metrics[field]={value,observedAt:receivedAt};
          touched=true;
          // 同步顶层展示字段
          if(field==='movementSigns')next.activity=value;
          else if(field==='someoneExists')next.presence=value;
          else if(field==='motionStatus')next.motion=value;
          else if(field==='heartBeat')next.heartOk=value;
          else if(field==='fallStatus')next.fall=value;
          else if(field==='residentStatus')next.resident=value;
          else if(field==='askForHelp')next.help=value;
        }
        if(params.fallPosition&&typeof params.fallPosition==='object'&&!Array.isArray(params.fallPosition)){
          metrics.fallPosition={value:params.fallPosition,observedAt:receivedAt};
          next.fallPosition=params.fallPosition;
          touched=true;
        }
        if(!touched)return;
        next.updated=formatDeviceTime(receivedAt);
        this.device=next;
      },
      async load(withSubs){
        if(this.loading)return;
        this.loading=true;this.error='';
        try{const raw=await DeviceApi.realtime(this.deviceId);if(this.pageVisible){this.device=mapDevice(raw);if(raw.subjectId)uni.setStorageSync('guard-recent-device-'+raw.subjectId,this.deviceId);if(this.device.isHub&&withSubs)this.loadHubSubDevices();}}
        catch(error){if(this.pageVisible){this.device=null;this.error=error?.message||'设备数据读取失败';}}
        // 实时订阅（设计 03 §3）：三方设备或云帆设备（直连但有实时帧）订阅 MQTT；其他设备保持 5s 轮询。
        finally{this.loading=false;if(this.pageVisible&&this.device){if(this.device.source==='三方'||this.device.isYunfan){if(this.stopRealtime)this.stopRealtime();this.stopRealtime=subscribeDevice(this.deviceId,event=>this.applyRealtime(event),state=>{this.streamState=state});}else{this.pollTimer=setTimeout(()=>this.load(),5000);}}}
      },
      // ---------- 2026-12-02 留言分流 + 主控子设备管理（用户规则） ----------
      openMessage(){
        if(this.device.isHub){
          // 主控本身：直开影子会话（聊天/语音/图片，im/frame 既有能力）
          if(this.device.hubPeerId)this.go('im/frame/index',{peerId:this.device.hubPeerId,peerName:this.device.subject||'主控设备'});
          else uni.showToast({title:'留言会话未就绪，请确认主控已绑定上线',icon:'none'});
          return;
        }
        // 子设备：留言归属主控，跳主控详情页
        if(this.device.hubDeviceId)this.go('device/detail',{id:this.device.hubDeviceId});
        else uni.showToast({title:'请先绑定主控设备',icon:'none'});
      },
      async loadHubSubDevices(){
        this.hubSubLoading=true;this.hubSubError='';
        try{const res=await DeviceApi.hubSubDevices(this.deviceId);this.hubSubDevices=res?.list||[];this.hubSubjectId=res?.subjectId||null;}
        catch(e){this.hubSubError=e?.message||'子设备读取失败';}
        finally{this.hubSubLoading=false;}
      },
      unbindSub(sub){
        uni.showModal({title:'解绑子设备',content:'确定将「'+sub.name+'」从守护对象解绑？解绑后不再接收该设备数据。',confirmColor:'#B03A2E',success:async({confirm})=>{
          if(!confirm)return;
          try{await DeviceApi.hubUnbind(sub.deviceId);uni.showToast({title:'已解绑',icon:'success'});this.loadHubSubDevices();}
          catch(e){uni.showToast({title:e?.message||'解绑失败',icon:'none'});}
        }});
      },
    },
  };
</script>

<style lang="scss">
  @import "@/sheep/guard/styles/page.scss";
  .gd-content { padding: 16px 16px calc(32px + env(safe-area-inset-bottom)); }

  /* ---------- 云帆健康卡风格（2026-11-25 设计 A，仅云帆分支）：无边框大圆角 + 状态色 hero ---------- */
  .hc-hero { border-radius: 20px; padding: 18px 20px 20px; margin-bottom: 12px; box-shadow: 0 3px 14px rgba(35,59,50,.03); }
  .hc-hero-safe { background: linear-gradient(180deg, #EDF4EC 0%, #FFFFFF 68%); }
  .hc-hero-warn { background: linear-gradient(180deg, #FBF2E4 0%, #FFFFFF 68%); }
  .hc-hero-danger { background: linear-gradient(180deg, #FDECEA 0%, #FFFFFF 68%); }
  .hc-hero-top { display: flex; align-items: center; gap: 6px; }
  .hc-hero-dot { width: 7px; height: 7px; border-radius: 50%; background: #5C9777; box-shadow: 0 0 0 3px rgba(92,151,119,.18); }
  .hc-hero-dot-off { background: #A5AEA8; box-shadow: 0 0 0 3px rgba(165,174,168,.18); }
  .hc-hero-device { font-size: 12px; line-height: 20px; color: #6D7D74; }
  .hc-hero-main { display: flex; align-items: center; gap: 9px; margin-top: 12px; }
  .hc-hero-title { font-size: 25px; line-height: 34px; font-weight: 700; color: #233B32; }
  .hc-hero-danger .hc-hero-title { color: #B03A2E; }
  .hc-hero-warn .hc-hero-title { color: #B07A2E; }
  .hc-hero-sub { display: block; margin-top: 5px; font-size: 12px; line-height: 20px; color: #7A8980; }
  .hc-card { background: #FFFFFF; border-radius: 20px; padding: 18px 20px; margin-bottom: 12px; box-shadow: 0 3px 14px rgba(35,59,50,.03); }
  .hc-metric-head { display: flex; align-items: baseline; justify-content: space-between; }
  .hc-metric-label { font-size: 13px; line-height: 20px; color: #6D7D74; font-weight: 600; }
  .hc-metric-scale { font-size: 11px; line-height: 18px; color: #9AA49C; }
  .hc-metric-value-row { display: flex; align-items: baseline; margin: 4px 0 6px; }
  .hc-metric-value { font-size: 52px; line-height: 60px; font-weight: 700; color: #233B32; font-variant-numeric: tabular-nums; }
  .hc-metric-ecg { display: block; margin-top: 4px; }
  .hc-metric-legend { display: flex; align-items: center; gap: 6px; margin-top: 10px; font-size: 11px; line-height: 18px; color: #9AA49C; }
  .hc-legend-band { width: 18px; height: 9px; border-radius: 3px; background: rgba(83,138,115,.18); flex-shrink: 0; }
  .hc-chips { display: flex; flex-wrap: wrap; gap: 8px; }
  .hc-chip { display: flex; align-items: center; gap: 4px; padding: 7px 12px; border-radius: 12px; background: #F4F7F2; }
  .hc-chip-label { font-size: 12px; line-height: 18px; color: #7A8980; }
  .hc-chip-value { font-size: 13px; line-height: 18px; color: #233B32; font-weight: 600; }
  .hc-chip-danger { background: #FDECEA; }
  .hc-chip-danger .hc-chip-value { color: #B03A2E; }
  .hc-chip-warn { background: #FBF2E4; }
  .hc-chip-warn .hc-chip-value { color: #B07A2E; }
  .hc-position { display: block; margin-top: 10px; font-size: 11px; line-height: 18px; color: #8B9890; }
  .hc-actions { padding: 6px 20px; }
  .hc-action { display: flex; align-items: center; gap: 12px; width: 100%; min-height: 58px; padding: 10px 0; text-align: left; border-bottom: 1rpx solid #F0F4F0; }
  .hc-action:last-child { border-bottom: 0; }
  .hc-action-icon { display: flex; align-items: center; justify-content: center; width: 38px; height: 38px; border-radius: 12px; background: #F1F6F0; flex-shrink: 0; }
  .hc-action-icon-alert { background: #FBF2E4; }
  .hc-action-copy { flex: 1; min-width: 0; }
  .hc-action-title { display: block; font-size: 15px; line-height: 22px; font-weight: 600; color: #233B32; }
  .hc-action-sub { display: block; margin-top: 2px; font-size: 12px; line-height: 18px; color: #8B9890; }
  .hc-info { border-radius: 16px; padding: 4px 16px; background: rgba(255,255,255,.6); }
  .hc-info-row { display: flex; align-items: center; justify-content: space-between; gap: 12px; min-height: 38px; border-bottom: 1rpx solid #EDF0EC; }
  .hc-info-row:last-child { border-bottom: 0; }
  .hc-info-label { font-size: 12px; line-height: 18px; color: #9AA49C; flex-shrink: 0; }
  .hc-info-value { font-size: 12px; line-height: 18px; color: #6D7D74; text-align: right; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .gd-panel { background: #FFFFFF; border: 1rpx solid #E3E9E0; border-radius: 20px; overflow: hidden; box-shadow: 0 3px 14px rgba(35,59,50,.02); }
  .gd-device-heading { display: flex; align-items: center; }
  .gd-device-icon { width: 56px; height: 56px; flex-shrink: 0; display: flex; align-items: center; justify-content: center; border-radius: 17px; background: #EFF4EE; }
  .gd-device-icon image { width: 34px; height: 34px; }
  .gd-device-identity { flex: 1; min-width: 0; margin-left: 13px; }
  .gd-device-name { display: block; font-size: 20px; line-height: 28px; font-weight: 600; color: #233B32; }
  .gd-device-location { display: block; font-size: 13px; line-height: 20px; color: #7A8980; margin-top: 4px; }
  .gd-status { display: flex; align-items: center; padding: 3px 8px; border-radius: 20px; margin-left: 8px; color: #407A60; background: #F0F6EF; font-size: 12px; line-height: 20px; flex-shrink: 0; }
  .gd-status-dot { width: 5px; height: 5px; border-radius: 50%; background: #5C9777; margin-right: 5px; }
  .gd-status-offline { color: #8C9690; background: #F3F4F2; }
  .gd-status-offline .gd-status-dot { background: #A5AEA8; }
  .gd-tags { display: flex; flex-wrap: wrap; margin-top: 18px; margin-bottom: -6px; }
  .gd-tag { margin-right: 7px; margin-bottom: 6px; }
  .gd-section-heading { display: flex; align-items: center; justify-content: space-between; padding: 23px 3px 12px; }
  .gd-section-title { font-size: 15px; line-height: 22px; font-weight: 600; color: #3D5446; }
  .gd-updated { display: flex; align-items: center; font-size: 11px; color: #7A8980; }
  .gd-updated text { margin-left: 4px; }
  .gd-vitals { display: flex; }
  .gd-vital { flex: 1; min-width: 0; }
  .gd-vital + .gd-vital { border-left: 1rpx solid #E8EDE6; padding-left: 22px; }
  .gd-vital-label { display: flex; align-items: center; color: #6D7D74; font-size: 13px; }
  .gd-vital-label text { margin-left: 6px; }
  .gd-value-row { display: flex; align-items: baseline; flex-wrap: wrap; margin-top: 15px; margin-bottom: 7px; }
  .gd-value { font-size: 42px; line-height: 48px; font-weight: 600; color: #233B32; font-variant-numeric: tabular-nums; }
  .gd-unit { font-size: 12px; color: #8B9890; margin-left: 5px; font-weight: 400; }
  .gd-movement { display: flex; align-items: center; justify-content: space-between; border-top: 1rpx solid #EFF2ED; padding-top: 15px; margin-top: 18px; }
  .gd-vital-ecg { margin-top: 10px; }
  .gd-movement-ecg { margin-top: 12px; }
  /* 云帆实时监测（设计 03）：主数字+大波形 / 状态三格 / 安全胶囊 / 跌倒横幅 */
  .gd-yun-main { padding: 4px 0 2px; }
  .gd-yun-main .gd-value { font-size: 46px; }
  .gd-yun-ecg { margin-top: 12px; }
  .gd-yun-grid { display: flex; border-top: 1rpx solid #EFF2ED; margin-top: 16px; padding-top: 15px; }
  .gd-yun-cell { flex: 1; min-width: 0; text-align: center; }
  .gd-yun-cell + .gd-yun-cell { border-left: 1rpx solid #E8EDE6; }
  .gd-yun-cell-label { display: block; color: #6D7D74; font-size: 12px; line-height: 18px; }
  .gd-yun-cell-head { display: flex; align-items: center; justify-content: center; gap: 3px; }
  .gd-yun-cell-head text { margin-left: 0; }
  .gd-yun-cell-value { display: block; margin-top: 5px; color: #233B32; font-size: 16px; line-height: 24px; font-weight: 600; }
  .gd-yun-bad { color: #B07A2E; }
  .gd-activity-idle { color: #8B9890; }
  .gd-activity-active { color: #246A54; }
  .gd-activity-high { color: #B07A2E; }
  .gd-yun-safety { border-top: 1rpx solid #EFF2ED; margin-top: 16px; padding-top: 14px; }
  .gd-yun-safety-title { display: block; color: #6D7D74; font-size: 12px; line-height: 18px; margin-bottom: 8px; }
  .gd-yun-pills { display: flex; flex-wrap: wrap; gap: 8px; }
  .gd-yun-pill { padding: 4px 10px; border-radius: 8px; background: #F1F5F1; color: #7A8980; font-size: 12px; line-height: 18px; }
  .gd-yun-pill-danger-active { background: #FDECEA; color: #B03A2E; font-weight: 600; }
  .gd-yun-pill-warn-active { background: #FBF2E4; color: #B07A2E; font-weight: 600; }
  .gd-yun-position { display: block; margin-top: 8px; color: #8B9890; font-size: 11px; line-height: 18px; }
  .gd-fall-banner { display: flex; align-items: center; background: #FDECEA; border-radius: 8px; padding: 9px; margin-bottom: 14px; font-size: 12px; color: #B03A2E; font-weight: 600; }
  .gd-fall-banner text { margin-left: 5px; }
  .gd-movement-label { display: flex; align-items: center; color: #6D7D74; font-size: 13px; }
  .gd-movement-label text { margin-left: 6px; }
  .gd-movement-value { font-size: 18px; font-weight: 500; color: #3D5446; }
  .gd-primary { display: flex; align-items: center; justify-content: space-between; padding: 15px 16px; width: 100%; box-sizing: border-box; min-height: 52px; line-height: 24px; border-radius: 13px; background: #246A54; color: #FFFFFF; }
  .gd-primary-label { flex: 1; min-width: 0; text-align: left; margin-left: 10px; font-size: 16px; line-height: 24px; font-weight: 500; white-space: nowrap; }
  .gd-history { display: flex; align-items: center; justify-content: space-between; width: 100%; min-height: 54px; padding-top: 15px; }
  .gd-history-label { display: flex; align-items: center; font-size: 14px; color: #3D5446; }
  .gd-history-label text { margin-left: 9px; }
  .gd-history-more { display: flex; align-items: center; font-size: 12px; color: #8B9890; }
  .gd-history-more text { margin-right: 4px; }
  .gd-unsupported { display: flex; align-items: center; color: #7A8980; font-size: 14px; }
  .gd-unsupported text { margin-left: 8px; }
  .gd-muted { color: #8B9890; font-size: 12px; }
  .gd-state-summary { display: flex; align-items: center; padding: 6px 0; }
  .gd-state-summary > view { margin-left: 12px; }
  .gd-state-title { display: block; color: #3D5446; font-size: 16px; font-weight: 500; }
  .gd-state-description { display: block; color: #7A8980; font-size: 12px; line-height: 20px; margin-top: 5px; }
  .gd-stale { display: flex; align-items: center; background: #FAF4E9; border-radius: 8px; padding: 9px; margin-bottom: 18px; font-size: 12px; color: #8C704D; }
  .gd-stale text { margin-left: 5px; }
  /* ---------- 2026-12-02 维森体征扩展行 + 主控子设备管理 ---------- */
  .gd-ws-grid { display: flex; border-top: 1rpx solid #EFF2ED; margin-top: 16px; padding-top: 15px; }
  .gd-ws-cell { flex: 1; min-width: 0; text-align: center; }
  .gd-ws-cell + .gd-ws-cell { border-left: 1rpx solid #E8EDE6; }
  .gd-ws-label { display: block; color: #6D7D74; font-size: 12px; line-height: 18px; }
  .gd-ws-value { display: block; margin-top: 5px; color: #233B32; font-size: 16px; line-height: 24px; font-weight: 600; }
  .gd-ws-bad { color: #B07A2E; }
  .gd-ws-state { display: flex; align-items: center; justify-content: center; gap: 10px; min-height: 52px; color: #7A8980; font-size: 13px; }
  .gd-ws-retry { color: #246A54; font-size: 13px; text-decoration: underline; }
  .gd-sub-row { display: flex; align-items: center; justify-content: space-between; gap: 12px; padding: 11px 0; border-bottom: 1rpx solid #F0F4F0; }
  .gd-sub-copy { flex: 1; min-width: 0; }
  .gd-sub-name { display: block; font-size: 15px; line-height: 22px; font-weight: 500; color: #233B32; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .gd-sub-meta { display: block; margin-top: 2px; font-size: 12px; line-height: 18px; color: #8B9890; }
  .gd-sub-unbind { flex-shrink: 0; padding: 6px 14px; border-radius: 10px; border: 1rpx solid #E5C8C2; color: #B03A2E; font-size: 13px; line-height: 20px; background: #FDF6F4; }
  .gd-info-panel { padding: 4px 6px; }
  .gd-preview-note { display: block; font-size: 12px; line-height: 20px; color: #8B9890; text-align: center; margin-top: 22px; }
</style>
