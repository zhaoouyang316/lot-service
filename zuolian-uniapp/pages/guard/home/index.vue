<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" title="小享守护" navbar="none">
    <view class="guard-home">
      <view class="home-header" :style="{ paddingTop: headerStatusBarHeight + 'px' }">
        <view class="header-navigation" :style="{ height: headerNavHeight + 'px', paddingLeft: headerSideInset + 'px', paddingRight: headerSideInset + 'px' }"><text class="header-title">小享守护</text></view>
        <view class="header-actions">
          <button class="add-button" hover-class="home-add-pressed" @tap="addDevice"><uni-icons type="plusempty" :size="22" color="#246A54" /><text class="home-add-label">添加设备</text></button>
          <view v-if="!guestMode" class="header-device-summary"><text class="summary-count">{{ devices.length }}</text><text>台设备</text><view class="summary-divider"></view><text class="summary-dot"></text><text>{{ onlineDeviceCount }} 台在线</text></view>
        </view>
      </view>
      <view class="home-header-placeholder" :style="{ height: headerStatusBarHeight + headerNavHeight + 60 + 'px' }"></view>
      <view class="home-body">
        <view class="greeting-row"><text class="greeting-title">{{apiMode?'我的守护':'李女士，早上好'}}</text><text v-if="streamState" class="greeting-family">{{ streamState }}</text></view>
        <view v-if="apiError" class="record-source">{{apiError}}</view>
        <view v-if="subjects.length" class="subject-swiper-wrap">
          <swiper class="subject-swiper" :current="subjectIndex" :circular="subjects.length > 1" duration="240" @change="onSubjectSwiped">
            <swiper-item v-for="subject in subjects" :key="subject.id">
              <!-- 点击切换守护对象，只有确认未绑定主控时才弹出绑定。 -->
              <view class="subject-button" :class="{ 'subject-selected': selectedSubjectId === subject.id }" @tap="openSubjectHub(subject)"><view class="subject-avatar" :class="subject.id"><image class="subject-avatar-icon" src="/static/guard/icons/person.png" mode="aspectFit" /></view><view class="subject-button-text"><text class="subject-name">{{ subject.name }}</text><text class="subject-device-count">{{ subject.deviceCount }} 台设备</text></view><view v-if="hubSubjects[subject.id] === null" class="subject-hubless">未绑主控</view><view v-if="selectedSubjectId === subject.id" class="subject-selected-dot"></view></view>
            </swiper-item>
          </swiper>
          <view v-if="subjects.length > 1" class="subject-dots"><view v-for="(subject, index) in subjects" :key="subject.id" class="subject-dot" :class="{ active: index === subjectIndex }" @tap="selectedSubjectId = subject.id"></view></view>
        </view>

        <view v-if="!apiMode" class="attention-card">
          <view class="attention-heading"><view class="attention-marker">!</view><text>有一件求助需要处理</text><text class="attention-time">09:36</text></view>
          <view class="attention-main"><view class="attention-copy"><text class="attention-title">爸爸发起了求助</text><text class="attention-description">求助胸卡 · 暂无家人确认</text></view><button class="attention-button" @tap="go('messages/event', { id: 'sos' })">查看</button></view>
          <button class="secondary-attention" @tap="go('messages/event', { id: 'heart' })"><text class="secondary-dot"></text><text>另有 1 条心率记录提醒</text><image class="chevron-icon" src="/static/guard/icons/chevron.png" mode="aspectFit" /></button>
        </view>

        <view class="card record-card">
          <view class="row-between"><text class="card-title">{{ guestMode || currentSubject.id == null ? '最近记录' : currentSubject.name + '的最近记录' }}</text><text v-if="!guestMode && currentSubject.updatedAt" class="record-person">{{ relativeDeviceTime(currentSubject.updatedAt) }}</text></view>
          <template v-if="guestMode || !hasRecentRecord">
            <view class="metric-grid">
              <view v-for="label in (currentSubject.isYun ? ['活动量', '当前状态', '安全状态', '最近上报'] : ['心率', '呼吸频率', '体动', '最近上报'])" :key="label" class="metric-cell">
                <text class="metric-value">—</text>
                <text class="metric-label">{{ label }}</text>
                <view v-if="label !== '最近上报'" class="metric-empty-chart" />
              </view>
            </view>
            <text class="guest-empty">{{ guestMode ? '添加设备后可查看体征记录' : '暂无上报记录' }}</text>
          </template>
          <template v-else-if="currentSubject.isYun">
          <!-- 云帆跌倒雷达四格卡（2026-11-24 小程序展示设计 01）：活动量心电图 + 当前状态 + 安全胶囊 + 最近上报 -->
          <view class="metric-grid">
            <view class="metric-cell"><view class="metric-number-row"><text class="metric-value">{{ currentSubject.activity ?? '—' }}</text></view><text class="metric-label">活动量</text><s-guard-ecg :animate="Boolean(currentSubject.online)" class="metric-ecg" :value="currentSubject.activity" :reset-key="currentSubject.deviceId" /></view>
            <view class="metric-cell">
              <view class="metric-number-row"><text class="metric-value metric-text-value">{{ presenceText }}</text></view>
              <text class="metric-label" :class="{ 'metric-heart-bad': heartBad }">当前状态{{ heartBad ? ' · 心跳异常' : (currentSubject.heartOk === 1 ? ' · 心跳正常' : '') }}</text>
            </view>
            <view class="metric-cell" :class="{ 'metric-alert-cell': alertLevel }">
              <view class="metric-number-row"><text class="metric-value metric-text-value" :class="'metric-alert-' + (alertLevel || 'safe')">{{ alertText || '安全' }}</text></view>
              <text class="metric-label">安全状态</text>
            </view>
            <view class="metric-cell" :class="{ 'metric-upload-cell': currentSubject.updatedAt }">
              <text class="metric-value" :class="{ 'time-value': currentSubject.updatedAt }">{{ clockDeviceTime(currentSubject.updatedAt) }}</text>
              <view v-if="currentSubject.updatedAt" class="metric-upload-status">
                <text class="metric-label">最近上报</text>
                <text v-if="relativeDeviceTime(currentSubject.updatedAt)" class="metric-upload-age">
                  · {{ relativeDeviceTime(currentSubject.updatedAt) }}
                </text>
              </view>
              <text v-else class="metric-label">最近上报</text>
            </view>
          </view>
          <view class="record-source"><image class="source-icon" src="/static/guard/icons/device.png" mode="aspectFit" /><text>{{ currentSubject.source }} · {{ currentSubject.updatedAt ? clockDeviceTime(currentSubject.updatedAt) + ' 更新' : '暂无上报' }}{{ currentSubject.deviceId && !currentSubject.online ? ' · ' + currentSubject.stateText : '' }}</text></view>
          </template>
          <template v-else>
          <view class="metric-grid">
            <view class="metric-cell"><view class="metric-number-row"><text class="metric-value">{{ currentSubject.heart ?? '—' }}</text><text class="metric-unit">次/分</text></view><text class="metric-label">心率</text><s-guard-ecg :animate="Boolean(currentSubject.online)" class="metric-ecg" :value="currentSubject.heart" :reset-key="currentSubject.deviceId" /></view>
            <view class="metric-cell"><view class="metric-number-row"><text class="metric-value">{{ currentSubject.breath ?? '—' }}</text><text class="metric-unit">次/分</text></view><text class="metric-label">呼吸频率</text><s-guard-ecg :animate="Boolean(currentSubject.online)" class="metric-ecg" :value="currentSubject.breath" :reset-key="currentSubject.deviceId" /></view>
            <view class="metric-cell"><view class="metric-number-row"><text class="metric-value">{{ currentSubject.movement ?? '—' }}</text><text class="metric-unit">原始值</text></view><text class="metric-label">体动</text><s-guard-ecg :animate="Boolean(currentSubject.online)" class="metric-ecg" :value="currentSubject.movement" :reset-key="currentSubject.deviceId" /></view>
            <view class="metric-cell" :class="{ 'metric-upload-cell': currentSubject.updatedAt }">
              <text class="metric-value" :class="{ 'time-value': currentSubject.updatedAt }">{{ clockDeviceTime(currentSubject.updatedAt) }}</text>
              <view v-if="currentSubject.updatedAt" class="metric-upload-status">
                <text class="metric-label">最近上报</text>
                <text v-if="relativeDeviceTime(currentSubject.updatedAt)" class="metric-upload-age">
                  · {{ relativeDeviceTime(currentSubject.updatedAt) }}
                </text>
              </view>
              <text v-else class="metric-label">最近上报</text>
            </view>
          </view>
          <view class="record-source"><image class="source-icon" src="/static/guard/icons/bed.png" mode="aspectFit" /><text>{{ currentSubject.source }} · {{ currentSubject.updatedAt ? clockDeviceTime(currentSubject.updatedAt) + ' 更新' : '暂无上报' }}{{ currentSubject.deviceId && !currentSubject.online ? ' · ' + currentSubject.stateText : '' }}</text></view>
          </template>
        </view>

        <view class="card interaction-card">
          <view class="row-between letter-heading">
            <text class="card-title">家人互动</text>
            <view v-if="!guestMode" class="letter-heading-links">
              <button v-if="letters.length" class="letter-all" @tap="go('im/letters')">
                <text>全部家书</text><uni-icons type="right" :size="14" color="#507660" />
              </button>
              <button class="letter-all" @tap="go('voip/records')">
                <text>通话记录</text><uni-icons type="right" :size="14" color="#507660" />
              </button>
            </view>
          </view>
          <template v-if="!guestMode && letters.length">
            <swiper class="letter-swiper" :current="letterIndex" :circular="letters.length > 1" @change="onLetterSwiped">
              <swiper-item v-for="peer in letters" :key="peer.peerId">
                <view class="family-reply">
                  <button class="letter-conversation" @tap="openChat(peer)">
                    <view class="voice-avatar"><text class="letter-initial">{{ peer.initial }}</text></view>
                    <view class="reply-content">
                      <view class="letter-name-row">
                        <text class="letter-name">{{ peer.name }}</text>
                        <text v-if="peer.unread" class="letter-unread">{{ peer.unread > 99 ? '99+' : peer.unread }}</text>
                      </view>
                      <text class="reply-text">{{ peer.preview || '暂无家书' }}</text>
                      <text v-if="peer.time" class="letter-time">{{ peer.time }}</text>
                    </view>
                  </button>
                  <button v-if="peer.voiceUrl" class="voice-button" :class="{ 'voice-button-playing': letterPlayingId === peer.lastMessageId }" @tap="toggleLetterVoice(peer)">
                    <image v-if="letterPlayingId !== peer.lastMessageId" class="play-icon" src="/static/guard/icons/play-active.png" mode="aspectFit" />
                    <text>{{ letterPlayingId === peer.lastMessageId ? '停止' : '播放' }}</text>
                  </button>
                  <button v-else-if="peer.imageUrl" class="letter-thumb-button" aria-label="查看图片" @tap="previewLetterImage(peer)">
                    <image class="letter-thumb" :src="peer.imageUrl" mode="aspectFill" />
                  </button>
                  <button v-else class="letter-open" aria-label="查看对话" @tap="openChat(peer)">
                    <uni-icons type="right" :size="17" color="#507660" />
                  </button>
                </view>
              </swiper-item>
            </swiper>
            <view class="letter-footer">
              <text v-if="letters.length > 1" class="letter-position">左右滑动 · {{ letterIndex + 1 }}/{{ letters.length }}</text>
              <view v-if="quickRecordState === 'idle'" class="letter-tools">
                <button class="letter-tool" :class="{ 'letter-tool-active': quickTextPeer }" :disabled="quickSending || quickRecordState !== 'idle'" @tap="openQuickText">
                  <uni-icons type="compose" :size="18" color="#246A54" /><text>文字</text>
                </button>
                <button class="letter-tool" :disabled="quickSending" @tap="toggleQuickVoice">
                  <uni-icons type="sound" :size="18" color="#246A54" /><text>语音</text>
                </button>
                <button class="letter-tool" :disabled="quickSending || quickRecordState !== 'idle'" @tap="openVoipCall">
                  <uni-icons type="phone" :size="18" color="#246A54" /><text>通话</text>
                </button>
                <button class="letter-tool" :disabled="quickSending || quickRecordState !== 'idle'" @tap="sendQuickImage">
                  <uni-icons type="image" :size="18" color="#246A54" /><text>图片</text>
                </button>
              </view>
            </view>
            <view v-if="quickTextPeer && quickRecordState === 'idle'" class="quick-composer">
              <text class="quick-send-title">给 {{ quickTextPeer.name }} 留言</text>
              <view class="quick-input-field">
                <textarea class="quick-input" v-model="quickDraft" :focus="!quickEmojiOpen" :maxlength="500"
                  :disabled="quickSending || quickRecordState !== 'idle'" placeholder="写下想对家人说的话…"
                  placeholder-style="color: #6D7D74;" :cursor-spacing="72" @focus="quickEmojiOpen = false" />
              </view>
              <view class="quick-composer-actions">
                <button class="quick-emoji-button" :class="{ 'quick-emoji-active': quickEmojiOpen }"
                  :aria-label="quickEmojiOpen ? '返回文字输入' : '选择表情'" :disabled="quickSending" @tap="toggleQuickEmoji">
                  <text class="sicon-basic" aria-hidden="true"></text>
                </button>
                <button class="quick-send-close" :disabled="quickSending" @tap="closeQuickText">取消</button>
                <button class="quick-send-btn" :disabled="quickSending || quickRecordState !== 'idle' || !quickDraft.trim()" @tap="sendQuickText">
                  {{ quickSending ? '发送中…' : '发送' }}
                </button>
              </view>
              <view v-if="quickEmojiOpen && !quickSending" class="quick-emoji-panel">
                <s-guard-emoji-picker @select="appendQuickEmoji" />
              </view>
            </view>
            <view v-if="quickRecordState !== 'idle'" class="quick-recording">
              <view class="quick-recording-header">
                <view class="quick-recording-icon"><uni-icons type="sound" :size="19" color="#246A54" /></view>
                <view class="quick-recording-copy">
                  <text class="quick-recording-title">{{ quickRecordState === 'starting' ? '正在打开麦克风…' : quickRecordState === 'stopping' ? '正在结束录音…' : '录音中' }}</text>
                  <text class="quick-recording-recipient">发给 {{ quickVoicePeerName }}</text>
                </view>
                <text v-if="quickRecordState === 'recording'" class="quick-recording-time">{{ quickSeconds }} 秒</text>
              </view>
              <view class="quick-composer-actions">
                <button class="quick-send-close quick-recording-cancel" :disabled="quickRecordState === 'stopping'" @tap="cancelQuickRecording">取消</button>
                <button class="quick-send-btn" :disabled="quickRecordState !== 'recording'" @tap="stopQuickRecorder">结束并发送</button>
              </view>
            </view>
          </template>
          <view v-else class="letter-empty">
            <view class="voice-avatar"><uni-icons type="chat" :size="22" color="#507660" /></view>
            <view class="reply-content">
              <text class="letter-name">暂无家人留言</text>
              <text v-if="!guestMode" class="reply-text letter-empty-copy">绑定中控设备后即可互发家书</text>
            </view>
          </view>
        </view>

        <view class="card devices-card">
          <view class="row-between devices-heading"><text class="card-title">{{ guestMode ? '我的设备' : currentSubject.name + '的设备' }}</text><button class="all-button" @tap="go('device/list')"><text>全部</text><image class="chevron-icon" src="/static/guard/icons/chevron.png" mode="aspectFit" /></button></view>
          <text v-if="guestMode" class="guest-empty">添加设备后可查看设备状态</text>
          <scroll-view v-else class="device-scroll" scroll-x :show-scrollbar="false">
            <view class="device-row">
              <button v-for="device in visibleDevices" :key="device.id" class="device-mini" @tap="openDevice(device)"><view class="device-icon-wrap"><image class="device-icon" :src="'/static/guard/icons/' + device.icon + '.png'" mode="aspectFit" /></view><text class="device-name">{{ device.name }}</text><text class="device-origin">{{ device.origin }}</text><view class="device-location"><text>{{ device.location }}</text><text class="device-state-dot" :class="{ offline: !device.online }"></text><text>{{ device.online ? '在线' : '离线' }}</text></view></button>

            </view>
          </scroll-view>
        </view>

        <view class="menu-card">
          <button v-for="item in menu" :key="item.title" class="menu-row" @tap="openMenu(item)"><view class="menu-icon-wrap"><image class="menu-icon" :src="'/static/guard/icons/' + item.icon + '.png'" mode="aspectFit" /></view><view class="menu-content"><text class="menu-title">{{ item.title }}</text><text class="menu-subtitle">{{ item.icon === 'users' ? guardianCountLabel : item.subtitle }}</text></view><image class="chevron-icon" src="/static/guard/icons/chevron.png" mode="aspectFit" /></button>
        </view>
      </view>

      <s-guard-tabbar active="首页" />
      <s-guard-hub-binding :show="hubSheetVisible" :subject="hubSubject"
        @close="closeHubSheet" @bound="onHubBound" />
      <view v-if="previewPanel" class="preview-mask" @tap="previewPanel = null"><view class="preview-dialog" @tap.stop><text class="dialog-title">{{ previewPanel.title }}</text><text class="dialog-body">{{ previewPanel.message }}</text><button class="dialog-button" @tap="previewPanel = null">知道了</button></view></view>
    </view>
  </s-layout>
</template>

<script>
  import { goGuard, demoDevices } from '@/sheep/guard/demo';
  import VoipApi from '@/sheep/api/guard/voip';
  import { showAuthModal } from '@/sheep/hooks/useModal';
  import { buildGuardPeople } from '@/sheep/guard/subjects';
  import { deviceApiEnabled, clockDeviceTime, loadDevices, relativeDeviceTime, DeviceApi,
    yunfanPresenceText, yunfanAlertText, yunfanAlertLevel, yunfanHasData } from '@/sheep/guard/devices';
  import { subscribeDevices as subscribeWebSocketDevices } from '@/sheep/guard/home-realtime';
  import { subscribeDevices as subscribeMqttDevices } from '@/sheep/guard/mqtt-realtime';
  // Realtime transport switch: true = MQTT direct link (wss -> APISIX /guard-mqtt/* -> EMQX,
  // topic guard/realtime/v1/{deviceId}); otherwise the internal guard WebSocket. Same
  // subscribe contract, so applyRealtime and the call site stay unchanged.
  const subscribeDevices = import.meta.env.SHOPRO_GUARD_REALTIME_MQTT === 'true' ? subscribeMqttDevices : subscribeWebSocketDevices;
  import $store from '@/sheep/store';
  import ImApi, { ImContentType } from '@/sheep/api/im';
  const vitalFields = { heartRate: 'heart', breathRate: 'breath', bodyMontion: 'movement' };
  // 首页家书卡语音播放：模块级单例（主包不能引 frame 分包的 playVoice，自带轻量版；只播网络 URL）
  let homeLetterAudio = null;
  function destroyLetterAudio() { if (homeLetterAudio) { const ctx = homeLetterAudio; homeLetterAudio = null; ctx.destroy(); } }
  let quickRecorder;
  let quickRecordingSession;
  // Only device data switches to live API; other business sections remain visual demonstrations.
  export default {
    data() {
      const todayAt = (hours, minutes) => new Date().setHours(hours, minutes, 0, 0);
      return {
        previewPanel: null,apiMode:deviceApiEnabled,apiError:'',streamState:'',subscribed:'',stopRealtime:null,userStore:$store('user'),
        letters: [], letterIndex: 0, letterPlayingId: '',
        quickTextPeer: null, quickDraft: '', quickEmojiOpen: false, quickRecordState: 'idle', quickVoicePeerName: '', quickSeconds: 0, quickSending: false, lettersVersion: 0,
        deviceLoadVersion: 0,
        hubSubjects: {}, ownedSubjects: [], hubSubjectsLoaded: false, hubSubjectsError: false, hubLoadVersion: 0, hubTapVersion: 0, hubSheetVisible: false, hubSubject: null,
        selectedSubjectId: 'father',
        subjects: deviceApiEnabled?[]:[
          { id: 'father', name: '爸爸', deviceCount: 2, heart: 68, breath: 15, movement: 0, source: '智能睡测仪', updatedAt: todayAt(9, 41), reply: '“都好，别惦记。”' },
          { id: 'mother', name: '妈妈', deviceCount: 2, heart: 72, breath: 17, movement: 1, source: '健康评估垫', updatedAt: todayAt(9, 28), reply: '“中午记得好好吃饭。”' },
        ],
        headerStatusBarHeight: 0,
        headerNavHeight: 48,
        headerSideInset: 88,
        devices: deviceApiEnabled?[]:demoDevices.map(device => ({ ...device, subjectId: device.subject === '爸爸' ? 'father' : device.subject === '妈妈' ? 'mother' : null, location: device.room, origin: device.vendor + ' · ' + device.source + (device.gatewayId ? ' · 子设备' : '') })),
        menu: [
          { title: '家庭与成员', subtitle: '', icon: 'users' },
          { title: '订阅与档位', subtitle: '查看套餐与服务', icon: 'layers' },
          { title: '隐私与授权', subtitle: '管理分享范围', icon: 'shield' },
          { title: '今日晨报', subtitle: '每天 07:30 自动生成', icon: 'message' },
        ],
      };
    },
    computed: {
      guardianCountLabel() {
        if (this.guestMode) return '查看守护档案';
        if (this.apiMode && this.hubSubjectsError) return '人数暂不可用';
        if (this.apiMode && !this.hubSubjectsLoaded) return '正在读取…';
        return buildGuardPeople(this.devices, this.ownedSubjects).length + ' 位守护对象';
      },
      loggedIn() { return this.userStore.isLogin; },
      guestMode() { return this.apiMode && !this.loggedIn; },
      subjectIndex() { return Math.max(0, this.subjects.findIndex(subject => subject.id === this.selectedSubjectId)); },
      currentSubject() { return this.subjects.find(subject => subject.id === this.selectedSubjectId) || this.subjects[0] || {id:null,name:'暂无守护对象',heart:null,breath:null,movement:null,source:'暂无数据',updatedAt:null}; },
      hasRecentRecord() {
        const { updatedAt, heart, breath, movement, isYun } = this.currentSubject;
        if (isYun) return Boolean(updatedAt) || yunfanHasData(this.currentSubject);
        return Boolean(updatedAt) || [heart, breath, movement].some(value => value != null);
      },
      // ---------- 云帆四格卡派生（设计 01） ----------
      presenceText() { return yunfanPresenceText(this.currentSubject); },
      alertLevel() { return yunfanAlertLevel(this.currentSubject); },
      alertText() { return yunfanAlertText(this.currentSubject); },
      heartBad() { return Number(this.currentSubject.heartOk) === 0; },
      visibleDevices() { return this.devices.filter(device => device.subjectId === this.currentSubject.id); },
      quickPeer() { return this.letters[this.letterIndex] || null; },
      onlineDeviceCount() { return this.devices.filter(device => device.online).length; },
    },
    watch: {
      loggedIn(value) {
        if (!this.apiMode) return;
        if (value) {
          this.loadDeviceData();
          this.loadLetters();
        } else {
          this.cancelDeviceLoad();
          this.cancelQuickRecording();
          this.closeQuickText();
          this.devices = [];
          this.subjects = [];
          this.ownedSubjects = [];
          this.hubSubjects = {};
          this.hubSubjectsLoaded = false;
          this.hubSubjectsError = false;
          this.hubSheetVisible = false;
          this.letters = [];
          this.letterIndex = 0;
          this.apiError = '';
          this.streamState = '';
        }
      },
      selectedSubjectId() {
        if (this.hubSubject?.id !== this.selectedSubjectId) this.hubSheetVisible = false;
      },
    },
    onLoad() { this.updateHeaderMetrics(); },
    onShow(){if(this.apiMode && this.loggedIn){this.loadDeviceData();this.loadLetters();}},
    onHide(){this.cancelDeviceLoad();this.stopLetterPlay();this.cancelQuickRecording();},
    onUnload(){this.cancelDeviceLoad();this.stopLetterPlay();this.cancelQuickRecording();},
    onResize() { this.updateHeaderMetrics(); },
    methods: {
      // 2026-11-23 改走微信硬件 VOIP（guard 域新方案）：按当前家书卡的 peerId 从 device/list
      // 匹配 hubDeviceId/sn 后跳 voip/call（原 im/call LiveKit/H5 测试页已于 2026-11-23 删除）。
      async openVoipCall() {
        if (!this.loggedIn || this.quickSending || this.quickRecordState !== 'idle') return;
        this.stopLetterPlay();
        const peer = this.quickPeer;
        if (!peer) return;
        try {
          const list = await VoipApi.deviceList();
          const hub = (list || []).find((row) => String(row.peerId) === String(peer.peerId));
          if (!hub || !hub.hubDeviceId) { uni.showToast({ icon: 'none', title: '该会话暂不支持通话' }); return; }
          if (!hub.registered || !hub.sn) { uni.showToast({ icon: 'none', title: '设备暂未开通通话' }); return; }
          goGuard('voip/call', {
            hubDeviceId: hub.hubDeviceId,
            sn: hub.sn,
            peerName: peer.name || hub.name || '',
          });
        } catch (e) {
          uni.showToast({ icon: 'none', title: e?.message || '通话服务暂不可用' });
        }
      },
      clockDeviceTime, relativeDeviceTime,
      onSubjectSwiped(event) { const subject = this.subjects[event?.detail?.current]; if (subject && subject.id !== this.selectedSubjectId) this.selectedSubjectId = subject.id; },
      addDevice() {
        if (this.guestMode) return showAuthModal('guardQuickLogin');
        this.go('device/add');
      },
      async loadHubSubjects() {
        if (!this.loggedIn) return;
        const version = ++this.hubLoadVersion;
        try {
          const response = await DeviceApi.mySubjectList();
          if (version !== this.hubLoadVersion || !this.loggedIn) return;
          this.ownedSubjects = response?.list || [];
          const map = {};
          for (const item of this.ownedSubjects) map[item.subjectId] = item.hubDeviceId ?? null;
          this.hubSubjects = map;
          this.hubSubjectsLoaded = true;
          this.hubSubjectsError = false;
          return map;
        } catch (error) {
          if (version !== this.hubLoadVersion || !this.loggedIn) return;
          this.hubSubjectsError = true;
        }
      },
      async openSubjectHub(subject) {
        if (!subject?.id || this.guestMode) return;
        const tapVersion = ++this.hubTapVersion;
        this.selectedSubjectId = subject.id;
        this.hubSheetVisible = false;
        if (this.hubSubjects[subject.id]) return;
        // 缓存的未绑定状态可能已被个人中心或后台更新，弹窗前先重新确认。
        const fresh = await this.loadHubSubjects();
        if (tapVersion !== this.hubTapVersion || !this.loggedIn || this.selectedSubjectId !== subject.id) return;
        if (fresh?.[subject.id] !== null || this.hubSubjects[subject.id] !== null) return;
        this.hubSubject = { id: subject.id, name: subject.name, hubDeviceId: null };
        this.hubSheetVisible = true;
      },
      closeHubSheet() { this.hubSheetVisible = false; },
      onHubBound(result) {
        if (!this.loggedIn) return;
        this.hubTapVersion++;
        this.hubSheetVisible = false;
        this.hubSubjects = { ...this.hubSubjects, [result.subjectId]: result.hubDeviceId };
        this.loadHubSubjects();
      },
      cancelDeviceLoad() {
        this.deviceLoadVersion++;
        this.hubLoadVersion++;
        this.hubSheetVisible = false;
        this.stopRealtimeFlow();
      },
      async loadDeviceData(){
        if (!this.loggedIn) return;
        const version = ++this.deviceLoadVersion;
        this.apiError='';
        try{
          const devices = await loadDevices();
          if (version !== this.deviceLoadVersion || !this.loggedIn) return;
          const previousDevices=new Map(this.devices.map(device=>[device.id,device]));
          this.devices=devices.map(device=>{
            const previous=previousDevices.get(device.id);
            const snapshot={...device,location:device.room,origin:device.source+' · '+device.topology};
            return previous && previous.subjectId===device.subjectId ? this.mergeVitals(snapshot,previous.metrics) : snapshot;
          });
          this.rebuildSubjects();
          if(!this.devices.length)this.apiError='尚未分配设备，请联系管理员';
        }catch(error){
          if (version !== this.deviceLoadVersion || !this.loggedIn) return;
          this.apiError=error?.message||'设备数据读取失败';
        }
        this.loadHubSubjects();
        this.startRealtime();
      },
      // Realtime feed: one socket, one multi-device ticket; restart only when the device set changes.
      startRealtime(){
        const ids=this.devices.map(d=>d.id).filter(Boolean).slice(0,20);
        const signature=ids.join(',');
        if(!signature){this.stopRealtimeFlow();return;}
        if(signature===this.subscribed)return;
        this.stopRealtimeFlow();
        this.subscribed=signature;
        try {
          this.stopRealtime=subscribeDevices(ids,event=>this.applyRealtime(event),text=>{this.streamState=text;});
        } catch (error) {
          this.subscribed='';
          this.streamState='实时连接失败';
        }
      },
      stopRealtimeFlow(){
        const stop=this.stopRealtime;
        this.stopRealtime=null;
        this.subscribed='';
        this.streamState='';
        if(stop) stop();
      },
      applyRealtime(event){
        const index=this.devices.findIndex(d=>String(d.id)===String(event.deviceId));
        if(index<0)return;
        const device=this.devices[index];
        // 云帆帧：envelope.message = FDV6-W 原始 JSON（{version,method,params}），值均为字符串；
        // 中物云帧：message.payload。按设备模板分流解析（设计 00 §3）。
        if(device && device.isYunfan){
          if(event?.message?.type==='alarm'){ this.applyYunfanAlarm(event,index,device); return; }
          this.applyYunfanRealtime(event,index,device);
          return;
        }
        const payload=event?.message?.payload;
        if(!payload||typeof payload!=='object'||Array.isArray(payload))return;
        const receivedAt = Number(event.receivedAt) || Date.now();
        const incoming={};
        for(const field of Object.keys(vitalFields)){
          if(typeof payload[field]==='number'&&Number.isFinite(payload[field])) incoming[field]={value:payload[field],observedAt:receivedAt};
        }
        if(!Object.keys(incoming).length)return;
        this.devices.splice(index,1,this.mergeVitals(device,incoming));
        this.rebuildSubjects();
      },
      // 云帆告警帧（通道 A 应用内提醒，2026-11-24 三源）：弹窗 + 字段合入（alarm 帧属性字段在 message 顶层，
      // 包装成 params 复用 applyYunfanRealtime 合并；帧携带 fallPosition 等触发时刻快照）
      applyYunfanAlarm(event,index,device){
        const message=event?.message||{};
        const alertType=message.alertType||'FALL';
        const titles={FALL:'检测到跌倒',HEARTBEAT:'心跳异常',HELP:'语音呼救'};
        const copies={FALL:'检测到跌倒，请及时查看。',HEARTBEAT:'设备心跳异常，请检查设备状态。',HELP:'老人发起语音呼救，请及时回应。'};
        this.previewPanel={
          title:(device.subject?device.subject+' · ':'')+(titles[alertType]||'设备告警'),
          message:device.name+'（'+(device.room||'云帆跌倒雷达')+'）'+(copies[alertType]||''),
        };
        this.applyYunfanRealtime({...event,message:{params:message}},index,device);
      },
      // 云帆实时帧：事件驱动，只处理本帧出现的字段；movementSigns 数值 + 7 枚举 + fallPosition 结构。
      applyYunfanRealtime(event,index,device){
        const params=event?.message?.params;
        if(!params||typeof params!=='object'||Array.isArray(params))return;
        const receivedAt=Number(event.receivedAt)||Date.now();
        const incoming={};
        for(const field of ['movementSigns','online','heartBeat','someoneExists','motionStatus','fallStatus','residentStatus','askForHelp']){
          if(params[field]===undefined||params[field]===null)continue;
          const value=Number(params[field]);
          if(Number.isFinite(value)) incoming[field]={value,observedAt:receivedAt};
        }
        if(params.fallPosition&&typeof params.fallPosition==='object') incoming.fallPosition={value:params.fallPosition,observedAt:receivedAt};
        if(!Object.keys(incoming).length)return;
        this.devices.splice(index,1,this.mergeYunfanVitals(device,incoming));
        this.rebuildSubjects();
      },
      // 云帆字段合并（镜像 mergeVitals：observedAt 更新才覆盖，metrics 持久结构不变）
      mergeYunfanVitals(device,incoming){
        const next={...device,metrics:{...device.metrics}};
        for(const [field,value] of Object.entries(incoming||{})){
          const observedAt=Number(value?.observedAt)||0;
          const currentAt=Number(next.metrics[field]?.observedAt)||0;
          if(value?.value==null || (next.metrics[field]!=null && observedAt<=currentAt && observedAt>0)) continue;
          if(observedAt===0) continue; // 无时间戳的帧不参与覆盖（保守：保留已有值）
          next.metrics[field]=value;
        }
        const latestAt=Math.max(...Object.values(next.metrics).map(m=>Number(m?.observedAt)||0).filter(n=>n>0).concat(next.updatedAt||0));
        if(latestAt>(next.updatedAt||0)) next.updatedAt=latestAt;
        return next;
      },
      mergeVitals(device,incoming){
        const next={...device,metrics:{...device.metrics}};
        for(const [field,target] of Object.entries(vitalFields)){
          const value=incoming?.[field];
          const observedAt=Number(value?.observedAt)||0;
          const currentAt=Number(next.metrics[field]?.observedAt)||0;
          if(value?.value==null || (next[target]!=null && observedAt<=currentAt)) continue;
          next.metrics[field]=value;
          next[target]=value.value;
          if(observedAt>(next.updatedAt||0)) next.updatedAt=observedAt;
        }
        return next;
      },
      rebuildSubjects(){
        const ids=[...new Set(this.devices.map(d=>d.subjectId).filter(Boolean))];
        this.subjects=ids.map(id=>{
          const group=this.devices.filter(d=>d.subjectId===id);
          const recent=uni.getStorageSync('guard-recent-device-'+id);
          const withVitals=group.filter(device=>Object.values(vitalFields).some(field=>device[field]!=null)
            || (device.isYunfan && yunfanHasData(device)));
          const d=withVitals.find(device=>device.id===String(recent))
            || withVitals.reduce((latest,device)=>!latest||(device.updatedAt||0)>(latest.updatedAt||0)?device:latest,null)
            || group.find(device=>device.id===String(recent)) || group[0];
          // 云帆字段从 metrics 单一来源派生（实时合并只更新 metrics，避免 device 顶层字段陈旧）
          const m=d.metrics||{};
          return {id,deviceId:d.id,name:d.subject,deviceCount:group.length,heart:d.heart,breath:d.breath,movement:d.movement,
            isYun:Boolean(d.isYunfan),
            activity:d.isYunfan?(m.movementSigns?.value??null):null,
            presence:d.isYunfan?(m.someoneExists?.value??null):null,
            motion:d.isYunfan?(m.motionStatus?.value??null):null,
            heartOk:d.isYunfan?(m.heartBeat?.value??null):null,
            fall:d.isYunfan?(m.fallStatus?.value??null):null,
            resident:d.isYunfan?(m.residentStatus?.value??null):null,
            help:d.isYunfan?(m.askForHelp?.value??null):null,
            source:d.name,updatedAt:d.updatedAt,online:d.online,stateText:d.stateText,reply:'暂无新留言'};
        });
        if(!ids.includes(this.selectedSubjectId))this.selectedSubjectId=ids[0]||null;
      },
      updateHeaderMetrics() {
        // Platform-only API stays in this adapter; shared layout uses pixel measurements.
        try {
          const info = typeof uni.getWindowInfo === 'function' ? uni.getWindowInfo() : uni.getSystemInfoSync();
          const statusHeight = Math.max(0, Number(info.statusBarHeight) || 0);
          this.headerStatusBarHeight = statusHeight;
          this.headerNavHeight = 48;
          this.headerSideInset = 88;
          // #ifdef MP-WEIXIN
          const capsule = uni.getMenuButtonBoundingClientRect();
          if (capsule && capsule.height > 0 && capsule.top >= statusHeight && info.windowWidth > capsule.left) {
            this.headerNavHeight = Math.max(44, capsule.height + (capsule.top - statusHeight) * 2);
            this.headerSideInset = Math.max(88, info.windowWidth - capsule.left + 8);
          }
          // #endif
        } catch (error) {
          // Keep the default navigation height and status-bar safe area on older clients.
        }
      },
      showPreview(title, message) { this.previewPanel = { title, message }; },
      go: goGuard,
      openDevice(device) { goGuard('device/detail', { id: device.id }); },
      // 2026-11-23 欠账四项 + 第二批 demo 原型：四项菜单均改跳新 demo 页（纯跳转，不改业务逻辑）。
      openMenu(item) {
        const routes = { '家庭与成员': 'family/index', '订阅与档位': 'service/plan', '隐私与授权': 'consent/index', '今日晨报': 'brief/index' };
        goGuard(routes[item.title] || 'profile/section');
      },
      // ===== 家书卡（2026-11-17 需求 18）：轮播最新家书 + 快捷发送；数据与预览规则和 letters.vue 对齐 =====
      pad2(n) { return n < 10 ? '0' + n : '' + n; },
      formatLetterTime(value) {
        if (value == null) return '';
        const date = typeof value === 'number' ? new Date(value) : new Date(String(value).replace(/-/g, '/'));
        if (isNaN(date.getTime())) return '';
        const now = new Date();
        const hm = this.pad2(date.getHours()) + ':' + this.pad2(date.getMinutes());
        if (date.toDateString() === now.toDateString()) return '今天 ' + hm;
        const yesterday = new Date(now);
        yesterday.setDate(now.getDate() - 1);
        if (date.toDateString() === yesterday.toDateString()) return '昨天 ' + hm;
        if (date.getFullYear() === now.getFullYear()) return (date.getMonth() + 1) + '月' + date.getDate() + '日';
        return date.getFullYear() + '年' + (date.getMonth() + 1) + '月' + date.getDate() + '日';
      },
      toLetterRow(c) {
        const name = c.peerName || '守护对象';
        let preview = '', voiceUrl = '', imageUrl = '';
        if (c.lastMessageId == null) preview = '';
        else if (c.lastMessageStatus != null && c.lastMessageStatus !== 0) preview = '消息已撤回';
        else {
          // 魔数与 letters.vue 预览规则一致：2101 撤回事件 / 1204 好友 / 1610-1611 通话
          const type = Number(c.lastMessageType);
          let parsed = null;
          if (typeof c.lastMessageContent === 'string' && c.lastMessageContent) {
            try { parsed = JSON.parse(c.lastMessageContent); } catch (e) { parsed = null; }
          }
          if (type === 2101) preview = '撤回了一条消息';
          else if (type === 1204) preview = '已成为好友，可以互发留言了';
          else if (type === 1610 || type === 1611) preview = '[语音通话]';
          else if (type === ImContentType.VOICE) {
            preview = parsed && parsed.duration ? ('[语音] ' + parsed.duration + '"') : '[语音]';
            voiceUrl = String(parsed?.url || '').trim();
          } else if (type === ImContentType.IMAGE) {
            preview = '[图片]';
            imageUrl = String(parsed?.url || parsed?.picUrl || '').trim();
          } else preview = parsed && parsed.content ? String(parsed.content) : '';
        }
        return { peerId: String(c.peerId), name, initial: name.trim().charAt(0) || '家', time: this.formatLetterTime(c.lastMessageSendTime), preview, voiceUrl, imageUrl, unread: Number(c.unreadCount) || 0, lastMessageId: c.lastMessageId == null ? '' : String(c.lastMessageId) };
      },
      async loadLetters() {
        if (!this.loggedIn) return;
        const version = ++this.lettersVersion;
        try {
          const list = await ImApi.conversations();
          if (version !== this.lettersVersion || !this.loggedIn) return;
          this.letters = (list || []).filter(c => c.device).map(c => this.toLetterRow(c));
          if (this.letterIndex >= this.letters.length) this.letterIndex = 0;
        } catch (error) {
          // 首页家书卡非关键路径：失败静默保留旧数据，详细错误进 letters 页再看
        }
      },
      onLetterSwiped(event) { const index = event?.detail?.current; if (typeof index === 'number') this.letterIndex = index; },
      openChat(peer) { if (!peer) return; goGuard('im/frame/index', { peerId: peer.peerId, peerName: peer.name }); },
      stopLetterPlay() {
        destroyLetterAudio();
        this.letterPlayingId = '';
      },
      toggleLetterVoice(peer) {
        if (!peer || !peer.voiceUrl) return;
        if (this.letterPlayingId === peer.lastMessageId) { this.stopLetterPlay(); return; }
        destroyLetterAudio();
        const ctx = uni.createInnerAudioContext();
        ctx.obeyMuteSwitch = false;
        ctx.src = peer.voiceUrl; // 微信小程序 InnerAudioContext 只播网络 URL
        this.letterPlayingId = peer.lastMessageId;
        const reset = () => { if (homeLetterAudio === ctx) homeLetterAudio = null; if (this.letterPlayingId === peer.lastMessageId) this.letterPlayingId = ''; ctx.destroy(); };
        ctx.onEnded(reset);
        ctx.onStop(reset);
        ctx.onError(() => { reset(); uni.showToast({ title: '语音播放失败', icon: 'none' }); });
        homeLetterAudio = ctx;
        ctx.play();
      },
      previewLetterImage(peer) { if (peer?.imageUrl) uni.previewImage({ urls: [peer.imageUrl] }); },
      openQuickText() {
        if (!this.loggedIn || !this.quickPeer || this.quickSending || this.quickRecordState !== 'idle') return;
        if (this.quickTextPeer?.peerId === this.quickPeer.peerId) return;
        this.quickTextPeer = this.quickPeer;
        this.quickDraft = '';
        this.quickEmojiOpen = false;
      },
      closeQuickText() {
        this.quickTextPeer = null;
        this.quickDraft = '';
        this.quickEmojiOpen = false;
      },
      toggleQuickEmoji() {
        if (!this.quickTextPeer || this.quickSending) return;
        this.quickEmojiOpen = !this.quickEmojiOpen;
        if (this.quickEmojiOpen) uni.hideKeyboard();
      },
      appendQuickEmoji(symbol) {
        if (!this.quickEmojiOpen || this.quickSending) return;
        const draft = this.quickDraft + symbol;
        if (draft.length > 500) {
          uni.showToast({ title: '已达到字数上限', icon: 'none' });
          return;
        }
        this.quickDraft = draft;
      },
      async sendQuickText() {
        const content = this.quickDraft.trim();
        const peer = this.quickTextPeer;
        if (!this.loggedIn || !content || !peer || this.quickSending || this.quickRecordState !== 'idle') return;
        this.quickSending = true;
        try {
          await ImApi.sendMessage(peer.peerId, ImContentType.TEXT, JSON.stringify({ content }));
          this.closeQuickText();
          uni.showToast({ title: '已发送', icon: 'success' });
          this.loadLetters();
        } catch (error) {
          uni.showToast({ title: error?.message || '发送失败，请重试', icon: 'none' });
        } finally {
          this.quickSending = false;
        }
      },
      sendQuickImage() {
        const peer = this.quickPeer;
        if (!this.loggedIn || !peer || this.quickSending || this.quickRecordState !== 'idle') return;
        this.quickSending = true;
        uni.chooseImage({
          count: 1,
          success: async res => {
            const filePath = res.tempFilePaths && res.tempFilePaths[0];
            try {
              if (!filePath || !this.loggedIn) return;
              const url = await ImApi.uploadImage(filePath);
              if (!this.loggedIn) return;
              await ImApi.sendMessage(peer.peerId, ImContentType.IMAGE, JSON.stringify({ url }));
              uni.showToast({ title: '已发送', icon: 'success' });
              this.loadLetters();
            } catch (error) {
              uni.showToast({ title: error?.message || '发送失败，请重试', icon: 'none' });
            } finally {
              this.quickSending = false;
            }
          },
          fail: error => {
            this.quickSending = false;
            if (!/cancel/i.test(error?.errMsg || '')) uni.showToast({ title: '选择照片未成功', icon: 'none' });
          },
        });
      },
      toggleQuickVoice() {
        const peer = this.quickPeer;
        if (!this.loggedIn || !peer || this.quickSending || quickRecordingSession) return;
        try {
          if (!quickRecorder) {
            const manager = uni.getRecorderManager();
            manager.onStart(() => quickRecordingSession?.start());
            manager.onStop(result => quickRecordingSession?.finish(result));
            manager.onError(() => quickRecordingSession?.fail());
            quickRecorder = manager;
          }
        } catch (error) {
          uni.showToast({ title: '当前环境无法录音', icon: 'none' });
          return;
        }
        this.stopLetterPlay();
        this.quickRecordState = 'starting';
        this.quickVoicePeerName = peer.name;
        this.quickSeconds = 0;
        let timer;
        const reset = () => {
          clearInterval(timer);
          quickRecordingSession = null;
          this.quickRecordState = 'idle';
          this.quickVoicePeerName = '';
        };
        const session = {
          cancelled: false,
          start: () => {
            this.quickRecordState = 'recording';
            if (session.cancelled) {
              this.stopQuickRecorder();
              return;
            }
            timer = setInterval(() => this.quickSeconds++, 1000);
          },
          finish: (result) => {
            reset();
            if (session.cancelled || !this.loggedIn || !result?.tempFilePath) return;
            const duration = Math.max(1, Math.round((result.duration || this.quickSeconds * 1000) / 1000));
            this.sendQuickVoice(peer, result.tempFilePath, duration, result.fileSize || 0);
          },
          fail: () => {
            reset();
            if (!session.cancelled) uni.showToast({ title: '录音失败，请检查麦克风权限', icon: 'none' });
          },
        };
        quickRecordingSession = session;
        try { quickRecorder.start({ format: 'mp3', duration: 180000 }); } catch (error) { session.fail(); }
      },
      stopQuickRecorder() {
        if (this.quickRecordState !== 'recording') return;
        this.quickRecordState = 'stopping';
        try { quickRecorder.stop(); } catch (error) { quickRecordingSession?.fail(); }
      },
      cancelQuickRecording() {
        if (this.quickRecordState === 'idle' || !quickRecordingSession) return;
        quickRecordingSession.cancelled = true;
        if (this.quickRecordState === 'recording') this.stopQuickRecorder();
      },
      async sendQuickVoice(peer, filePath, duration, size) {
        if (!this.loggedIn || this.quickSending) return;
        this.quickSending = true;
        try {
          const url = await ImApi.uploadVoice(filePath);
          if (!this.loggedIn) return;
          await ImApi.sendMessage(peer.peerId, ImContentType.VOICE, JSON.stringify({ url, duration, size }));
          uni.showToast({ title: '已发送', icon: 'success' });
          this.loadLetters();
        } catch (error) {
          uni.showToast({ title: error?.message || '发送失败，请重试', icon: 'none' });
        } finally {
          this.quickSending = false;
        }
      },
    },
  };
</script>

<style scoped>
  .guard-home { background: #F6F7F3; color: #233B32; min-height: 100vh; padding-bottom: calc(100px + env(safe-area-inset-bottom)); box-sizing: border-box; font-family: -apple-system, BlinkMacSystemFont, 'PingFang SC', 'Microsoft YaHei', sans-serif; line-height: 1.55; }
  .guard-home view, .guard-home button, .guard-home text, .guard-home image { box-sizing: border-box; }
  .guard-home button { margin: 0; padding: 0; border: 0; line-height: 1.5; font-family: inherit; background: transparent; color: inherit; }
  .guard-home button::after { border: 0; }
  .home-header { position: fixed; top: 0; left: 0; right: 0; z-index: 30; background: #F6F7F3; border-bottom: 1rpx solid #E3E9E0; }
  .home-header-placeholder { margin-bottom: 24rpx; }
  .header-navigation { display: flex; align-items: center; justify-content: center; width: 100%; }
  .header-title { text-align: center; font-size: 18px; font-weight: 600; color: #233B32; white-space: nowrap; letter-spacing: .4px; }
  .header-actions { height: 60px; display: flex; align-items: center; justify-content: space-between; padding: 6px 32rpx 10px; gap: 16rpx; }
  .guard-home .add-button { display: flex; align-items: center; justify-content: center; flex-shrink: 0; gap: 6px; min-height: 44px; padding: 0 12px; background: #E8F1E5; border: 0; color: #246A54; border-radius: 10px; box-shadow: none; white-space: nowrap; }
  .guard-home .home-add-pressed { background: #E5EEE1; }
  .home-add-label { font-size: 14px; font-weight: 500; line-height: 22px; }
  .header-device-summary { display: flex; align-items: center; justify-content: flex-end; gap: 4px; color: #6D7D74; font-size: 13px; white-space: nowrap; }
  .summary-count { color: #233B32; font-weight: 600; font-size: 15px; }
  .summary-divider { width: 1rpx; height: 12px; background: #D8DFE5; margin: 0 6px; }
  .summary-dot { width: 5px; height: 5px; background: #538A73; border-radius: 50%; margin-right: 1px; }
  .home-body { padding: 0 32rpx 24rpx; }
  .card { background: #FFFFFF; border: 1rpx solid #E3E9E0; border-radius: 16px; padding: 30rpx; margin-bottom: 24rpx; box-shadow: 0 3px 12px rgba(41,56,72,.018); }
  .guest-empty { display: block; margin-top: 12px; color: #6D7D74; font-size: 13px; line-height: 1.6; }
  .row-between { display: flex; align-items: center; justify-content: space-between; gap: 10px; }
  .card-title { font-size: 18px; font-weight: 600; line-height: 1.4; }
  .record-person { font-size: 13px; color: #6D7D74; }
  .metric-grid { display: flex; flex-wrap: wrap; justify-content: space-between; margin-top: 18px; }
  .metric-cell { width: calc(50% - 5px); background: #F1F5EF; border-radius: 10px; padding: 14px 12px; margin-bottom: 10px; }
  .metric-cell:nth-last-child(-n+2) { margin-bottom: 0; }
  .metric-upload-cell { display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 4px; text-align: center; }
  .metric-upload-status { display: flex; flex-wrap: wrap; align-items: center; justify-content: center; gap: 2px 4px; }
  .metric-upload-age { font-size: 12px; color: #6D7D74; white-space: nowrap; }
  .metric-number-row { display: flex; align-items: baseline; min-height: 40px; flex-wrap: wrap; }
  .metric-value { font-size: 30px; line-height: 1.3; font-weight: 600; color: #233B32; font-variant-numeric: tabular-nums; }
  .metric-unit { font-size: 13px; color: #6D7D74; margin-left: 4px; }
  .metric-label { display: block; font-size: 14px; color: #6D7D74; margin-top: 7px; }
  .metric-upload-cell .metric-label { margin-top: 0; }
  .metric-ecg { display: block; margin-top: 8px; }
  /* 云帆四格卡（设计 01）：文本型大数字（状态/安全胶囊格）与告警配色 */
  .metric-text-value { font-size: 22px; line-height: 40px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; max-width: 100%; }
  .metric-alert-safe { color: #246A54; }
  .metric-alert-fall, .metric-alert-help { color: #B03A2E; }
  .metric-alert-resident { color: #B07A2E; }
  .metric-alert-cell { background: #FDF3EF; }
  .metric-heart-bad { color: #B07A2E; }
  .metric-empty-chart { height: 36px; margin-top: 8px; border-radius: 8px; background-image: repeating-linear-gradient(90deg, #DCE9DE 0, #DCE9DE 1px, transparent 1px, transparent 16px), linear-gradient(transparent 17px, #DCE9DE 17px, #DCE9DE 18px, transparent 18px); }
  .time-value { font-size: 26px; font-weight: 600; line-height: 1.3; }
  .record-source { display: flex; align-items: center; gap: 6px; margin-top: 16px; padding-top: 14px; border-top: 1rpx solid #EDF0F3; font-size: 13px; color: #6D7D74; line-height: 1.6; }
  .source-icon { width: 16px; height: 16px; flex-shrink: 0; }
  .devices-card { padding-top: 18rpx; padding-bottom: 22rpx; }
  .devices-heading { margin-bottom: 8px; }
  .guard-home .all-button { display: flex; align-items: center; gap: 5px; min-height: 44px; padding: 0 2px 0 12px; color: #6D7D74; font-size: 14px; }
  .chevron-icon { width: 15px; height: 15px; flex-shrink: 0; opacity: .7; }
  .device-scroll { width: 100%; overflow-x: auto; scrollbar-width: none; }
  .device-scroll::-webkit-scrollbar { display: none; }
  .device-row { display: flex; padding-bottom: 3px; }
  .guard-home .device-mini { flex: 0 0 116px; width: 116px; background: #FFFFFF; border-radius: 12px; padding: 12px; margin-right: 10px; text-align: left; border: 1rpx solid #E3E9E0; }
  .device-icon-wrap { display: flex; align-items: center; justify-content: center; width: 42px; height: 42px; border-radius: 11px; background: #EEF2EC; margin-bottom: 13px; }
  .device-icon { width: 28px; height: 28px; display: block; flex-shrink: 0; }
  .device-name { display: block; font-size: 14px; line-height: 1.4; font-weight: 600; white-space: nowrap; }
  .device-location { display: flex; align-items: center; gap: 5px; font-size: 13px; color: #6D7D74; margin-top: 7px; white-space: nowrap; }
  .device-state-dot { width: 4px; height: 4px; background: #538A73; border-radius: 50%; margin-left: 3px; }
  .device-state-dot.offline { background: #A1ABB4; }
  .menu-card { background: #FFFFFF; border: 1rpx solid #E3E9E0; border-radius: 16px; overflow: hidden; }
  .guard-home .menu-row { display: flex; width: 100%; align-items: center; gap: 13px; padding: 17px 15px; text-align: left; border-bottom: 1rpx solid #EDF0F3; }
  .guard-home .menu-row:last-child { border-bottom: 0; }
  .menu-icon-wrap { width: 38px; height: 38px; flex-shrink: 0; border-radius: 10px; background: #F2F5F7; display: flex; align-items: center; justify-content: center; }
  .menu-icon { width: 23px; height: 23px; }
  .menu-content { flex: 1; min-width: 0; }
  .menu-title { display: block; font-size: 16px; font-weight: 500; }
  .menu-subtitle { display: block; font-size: 13px; color: #6D7D74; margin-top: 4px; }
  .preview-mask { position: fixed; top: 0; bottom: 0; left: 0; right: 0; background: #22314066; display: flex; align-items: center; justify-content: center; padding: 24px; z-index: 100; }
  .preview-dialog { width: 100%; max-width: 320px; background: white; padding: 24px; border-radius: 16px; }
  .dialog-title { font-size: 20px; font-weight: 600; display: block; }
  .dialog-body { display: block; font-size: 16px; color: #6D7D74; line-height: 1.8; margin: 16px 0 24px; }
  .guard-home .dialog-button { background: #E8F1E9; border: 1rpx solid #D1DFD1; border-radius: 10px; color: #246A54; font-size: 16px; min-height: 44px; padding: 10px; width: 100%; }

  .greeting-row { display: flex; align-items: baseline; justify-content: space-between; margin: 4px 0 18px; gap: 12px; }
  .greeting-title { color: #233B32; font-size: 22px; font-weight: 600; }
  .greeting-family { color: #6D7D74; font-size: 13px; }
  .subject-swiper-wrap { margin-bottom: 18px; }
  .subject-swiper { height: 78px; }
  .guard-home .subject-button { display: flex; align-items: center; gap: 10px; text-align: left; height: 100%; padding: 12px; border-radius: 14px; border: 1rpx solid #E3E9E0; background: #FFFFFF; }
  .subject-dots { display: flex; justify-content: center; gap: 6px; margin-top: 10px; }
  .subject-dot { width: 6px; height: 6px; border-radius: 3px; background: #C9D6CD; transition: width .2s ease, background .2s ease; }
  .subject-dot.active { width: 16px; background: #246A54; }
  .guard-home .subject-selected { background: #EAF1E8; border-color: #9FBEAA; }
  .subject-avatar { width: 40px; height: 40px; border-radius: 50%; background: #EAF0F3; display: flex; align-items: center; justify-content: center; flex-shrink: 0; }
  .subject-avatar.father { background: #E9E2D7; }
  .subject-avatar-icon { width: 25px; height: 25px; }
  .subject-button-text { flex: 1; min-width: 0; }
  .subject-name { display: block; font-size: 17px; font-weight: 600; }
  .subject-device-count { display: block; font-size: 13px; color: #6D7D74; margin-top: 3px; }
  .subject-selected-dot { width: 6px; height: 6px; border-radius: 50%; background: #246A54; flex-shrink: 0; }
  .guard-home .subject-hubless { flex-shrink: 0; margin-right: 6px; padding: 2px 7px; border-radius: 6px; background: #F1EEE2; color: #8A7B3D; font-size: 11px; font-weight: 600; }
  .attention-card { padding: 16px; background: #FFF6EE; border: 1rpx solid #EED4BD; border-radius: 16px; margin-bottom: 16px; }
  .attention-heading { display: flex; align-items: center; gap: 7px; color: #956034; font-size: 13px; font-weight: 500; }
  .attention-marker { width: 18px; height: 18px; line-height: 18px; border-radius: 50%; color: white; background: #BE7B47; text-align: center; font-weight: 600; }
  .attention-time { margin-left: auto; color: #987961; font-size: 12px; font-weight: 400; }
  .attention-main { display: flex; align-items: center; gap: 14px; margin: 12px 0; }
  .attention-copy { flex: 1; min-width: 0; }
  .attention-title { display: block; font-size: 19px; font-weight: 600; color: #233B32; }
  .attention-description { display: block; margin-top: 5px; font-size: 13px; color: #6D7D74; }
  .guard-home .attention-button { min-height: 44px; padding: 0 16px; border-radius: 10px; background: #97643E; color: white; font-size: 14px; display: flex; align-items: center; justify-content: center; flex-shrink: 0; }
  .guard-home .secondary-attention { width: 100%; display: flex; align-items: center; gap: 7px; text-align: left; padding-top: 11px; border-top: 1rpx solid #EEDBCC; min-height: 42px; color: #6D7D74; font-size: 13px; }
  .secondary-attention .chevron-icon { margin-left: auto; }
  .secondary-dot { width: 5px; height: 5px; background: #BF9163; border-radius: 50%; flex-shrink: 0; }
  .device-origin { display: block; font-size: 11px; color: #6D7D74; margin: 6px 0; white-space: nowrap; }
  .guard-home .device-mini { flex-basis: 132px; width: 132px; }

  /* 家书卡（2026-11-17 需求 18）：轮播 + 快捷发送 */
  .letter-heading { min-height: 44px; }
  .letter-heading-links { display: flex; align-items: center; gap: 14px; }
  .guard-home .letter-all { display: flex; align-items: center; min-height: 44px; gap: 3px; color: #396C56; font-size: 13px; }
  .letter-swiper { height: 98px; margin-top: 8px; }
  .family-reply, .letter-empty { display: flex; align-items: center; gap: 10px; padding: 12px; border: 1rpx solid #E2EBE0; border-radius: 14px; background: #F1F6EF; }
  .family-reply { height: 100%; }
  .letter-empty { min-height: 72px; margin-top: 8px; }
  .guard-home .letter-conversation { display: flex; flex: 1; align-items: center; gap: 10px; min-width: 0; min-height: 64px; text-align: left; border-radius: 10px; }
  .voice-avatar { display: flex; flex-shrink: 0; align-items: center; justify-content: center; width: 42px; height: 42px; border-radius: 50%; background: #DFEBDE; }
  .letter-initial { color: #246A54; font-size: 18px; font-weight: 600; }
  .reply-content { flex: 1; min-width: 0; }
  .letter-name-row { display: flex; align-items: center; gap: 6px; }
  .letter-name, .reply-text { display: block; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .letter-name { min-width: 0; color: #233B32; font-size: 16px; font-weight: 600; }
  .reply-text { margin-top: 2px; color: #4D6559; font-size: 14px; }
  .letter-empty-copy { white-space: normal; }
  .letter-time, .letter-position { color: #586E62; font-size: 12px; }
  .letter-time { display: block; margin-top: 3px; }
  .letter-unread { flex-shrink: 0; min-width: 18px; padding: 0 4px; border-radius: 9px; background: #A64438; color: #FFFFFF; font-size: 11px; line-height: 18px; text-align: center; }
  .guard-home .voice-button, .guard-home .letter-open, .guard-home .letter-thumb-button { display: flex; flex-shrink: 0; align-items: center; justify-content: center; min-width: 44px; min-height: 44px; border-radius: 12px; }
  .guard-home .voice-button { gap: 4px; padding: 0 8px; color: #246A54; background: #DFEBDE; font-size: 13px; }
  .guard-home .voice-button-playing { color: #FFFFFF; background: #246A54; }
  .play-icon { width: 15px; height: 15px; }
  .letter-thumb { display: block; width: 48px; height: 48px; border-radius: 10px; }
  .letter-footer { margin-top: 10px; }
  .letter-position { display: block; text-align: center; margin-bottom: 8px; }
  .letter-tools { display: flex; gap: 8px; }
  .guard-home .letter-tool { display: flex; flex: 1; align-items: center; justify-content: center; gap: 4px; min-width: 0; min-height: 44px; border: 1rpx solid #DFE9DE; border-radius: 10px; background: #F6F9F4; color: #246A54; font-size: 14px; white-space: nowrap; }
  .guard-home .letter-tool-active { background: #E6EFE3; border-color: #BDD5C3; }
  .guard-home .letter-tool[disabled], .guard-home .quick-send-btn[disabled] { opacity: .55; }
  .quick-composer { margin-top: 12px; padding: 12px; background: #F6F9F4; border: 1rpx solid #DFE9DE; border-radius: 12px; }
  .quick-send-title { display: block; margin-bottom: 8px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-size: 15px; font-weight: 600; color: #233B32; }
  .quick-input-field { padding: 10px; background: #FFFFFF; border: 1rpx solid #CFDED1; border-radius: 10px; }
  .quick-input { display: block; width: 100%; height: 76px; box-sizing: border-box; color: #233B32; font-size: 15px; line-height: 22px; }
  .quick-composer-actions { display: flex; justify-content: flex-end; gap: 8px; margin-top: 10px; }
  .guard-home .quick-emoji-button { display: flex; flex-shrink: 0; align-items: center; justify-content: center; width: 44px; min-height: 44px; margin-right: auto; border: 1rpx solid #D2DFD3; border-radius: 9px; background: #FFFFFF; color: #246A54; font-size: 24px; }
  .guard-home .quick-emoji-active { background: #E6EFE3; }
  .quick-emoji-panel { margin-top: 8px; padding-top: 4px; border-top: 1rpx solid #DFE9DE; }
  .guard-home .quick-send-close, .guard-home .quick-send-btn { display: flex; flex-shrink: 0; align-items: center; justify-content: center; width: auto; min-width: 64px; min-height: 44px; padding: 0 12px; border-radius: 9px; font-size: 14px; white-space: nowrap; }
  .guard-home .quick-send-close { color: #507660; }
  .guard-home .quick-send-btn { min-width: 76px; background: #205F4B; color: #FFFFFF; font-weight: 600; }
  .quick-recording { margin-top: 10px; padding: 12px; border: 1rpx solid #DFE9DE; border-radius: 12px; background: #F6F9F4; }
  .quick-recording-header { display: flex; align-items: center; gap: 8px; }
  .quick-recording-icon { display: flex; flex-shrink: 0; align-items: center; justify-content: center; width: 36px; height: 36px; border-radius: 10px; background: #E6EFE3; }
  .quick-recording-copy { flex: 1; min-width: 0; }
  .quick-recording-title { display: block; color: #233B32; font-size: 14px; font-weight: 600; }
  .quick-recording-recipient { display: block; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: #586E62; font-size: 12px; }
  .quick-recording-time { flex-shrink: 0; color: #246A54; font-size: 14px; font-weight: 600; font-variant-numeric: tabular-nums; }
  .guard-home .quick-recording-cancel { border: 1rpx solid #D2DFD3; background: #FFFFFF; }
  .guard-home .quick-recording-cancel[disabled] { opacity: .55; }
</style>
