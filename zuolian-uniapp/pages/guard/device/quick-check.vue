<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" :guardShowMenu="false" navbar="normal"
    color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{ color: '#F6F7F3' }" title="设备快检">
    <view class="guard-page qc-page">
      <view class="qc-content">
        <template v-if="device && device.quick">
          <view class="qc-hero">
            <view class="qc-device">
              <uni-icons type="scan" :size="17" color="#246A54" />
              <text class="qc-device-name">{{ device.name }}</text>
              <text v-if="device.subject" class="qc-device-subject">{{ device.subject }}</text>
            </view>
            <view class="qc-emblem">
              <uni-icons :type="statusIcon" :size="38" color="#246A54" />
            </view>
            <text class="qc-title">{{ stateLabel }}</text>
            <text class="qc-description">{{ stateDescription }}</text>
            <view v-if="tracking" class="qc-progress">
              <text class="qc-progress-value">{{ progressPercent }}%</text>
              <progress :percent="progressPercent" :stroke-width="6"
                activeColor="#246A54" backgroundColor="#D2E3D7" />
            </view>
            <text v-if="!apiMode" class="qc-preview">设计预览</text>
          </view>

          <uni-card :is-shadow="false" :border="false" margin="14px 0 0" padding="14px" spacing="0">
            <view class="qc-steps">
              <view v-for="(step, index) in steps" :key="step" class="qc-step"
                :class="{ 'qc-step-current': index === activeStep, 'qc-step-done': index < activeStep }">
                <view class="qc-step-dot">
                  <uni-icons v-if="index < activeStep || (reportReady && index === activeStep)"
                    type="checkmarkempty" :size="14" color="#246A54" />
                  <text v-else>{{ index + 1 }}</text>
                </view>
                <text>{{ step }}</text>
              </view>
            </view>
          </uni-card>

          <view v-if="error" class="qc-alert">
            <uni-icons type="info" :size="18" color="#885127" />
            <text>{{ error }}</text>
          </view>

          <view class="qc-actions">
            <button v-if="reportReady" class="ss-reset-button qc-primary" @tap="openReport">
              打开监测结果
              <uni-icons type="right" :size="16" color="#FFFFFF" />
            </button>
            <button v-else-if="reportFailed" class="ss-reset-button qc-primary"
              :disabled="loading || busy" @tap="retry">{{ busy ? '处理中…' : '重新获取报告' }}</button>
            <button v-else-if="canStart" class="ss-reset-button qc-primary"
              :disabled="loading || busy" @tap="start">{{ busy ? '处理中…' : activeSession ? '重新开始监测' : '开始监测' }}</button>
            <button v-if="canStop" class="ss-reset-button qc-secondary"
              :disabled="loading || busy" @tap="stop">{{ busy ? '处理中…' : '结束监测' }}</button>
            <button v-else-if="(reportReady || reportFailed) && !activeSession" class="ss-reset-button qc-secondary"
              :disabled="loading || busy" @tap="start">{{ busy ? '正在启动…' : '再测一次' }}</button>
            <button v-if="!apiMode" class="ss-reset-button qc-secondary"
              @tap="go('device/report', { id: device.id, mode: 'preview' })">预览简版报告</button>
          </view>
        </template>
        <view v-else class="qc-empty">
          <uni-icons :type="loading ? 'loop' : 'info'" :size="32" color="#246A54" />
          <text class="qc-title">{{ loading ? '正在读取设备' : error ? '读取设备失败' : '此设备暂不支持快检' }}</text>
          <text v-if="error && !loading" class="qc-description">{{ error }}</text>
          <button v-if="error && !loading" class="ss-reset-button qc-secondary" @tap="load">重新加载</button>
        </view>
      </view>
    </view>
  </s-layout>
</template>
<script>
  import { findDevice, goGuard, guardNotice } from '@/sheep/guard/demo';
  import { deviceApiEnabled, DeviceApi, mapDevice, quickCheckLabels } from '@/sheep/guard/devices';
  const ESTIMATED_DURATION_MS = 5 * 60 * 1000;
  export default {
    data() {
      return {
        device: null,
        deviceId: '',
        apiMode: deviceApiEnabled,
        session: null,
        busy: false,
        loading: false,
        error: '',
        requestId: '',
        visible: false,
        pollTimer: null,
        tickNow: Date.now(),
        tickTimer: null,
        steps: ['准备', '监测', '报告'],
      };
    },
    onLoad(q) {
      this.deviceId = q.id;
      if (!this.apiMode) this.device = findDevice(q.id);
    },
    onShow() {
      this.visible = true;
      this.startTicker();
      if (this.apiMode) {
        this.load();
      }
    },
    onHide() {
      this.visible = false;
      clearTimeout(this.pollTimer);
      this.stopTicker();
    },
    onUnload() {
      this.visible = false;
      clearTimeout(this.pollTimer);
      this.stopTicker();
    },
    computed: {
      stateLabel() {
        if (this.tracking) return '正在监测';
        if (this.reportPending) return '正在生成报告';
        return this.session
          ? quickCheckLabels[this.session.displayState] || '检测状态待确认'
          : '准备开始快检';
      },
      stateDescription() {
        if (this.reportReady) return '本次快检已完成，可以查看监测结果。';
        if (this.reportFailed) return '本次报告暂未获取成功，可重新获取。';
        if (this.reportPending) return '已收到报告通知，报告就绪后即可查看。';
        if (this.tracking) return this.progressPercent === 99
          ? '正在等待设备确认，请稍候。'
          : '请保持平稳，报告就绪后会在这里显示。';
        if (this.session?.displayState === 'STOPPED') return '本次监测已结束，可以重新开始。';
        // 2026-11-18 启动失败（START_UNKNOWN）时透出后端 lastError（含三方真实错误，如供应商拒绝/网络异常），
        // 失败原因不再被固定文案掩盖；UNKNOWN 语义不变：需先结束本轮监测再重试。
        if (this.session?.displayState === 'START_UNKNOWN')
          return this.session.lastError || '启动结果待确认，请先结束本轮监测后重试。';
        if (this.activeSession) return '请稍候，页面会自动更新检测状态。';
        return '请按设备要求就位，监测期间保持自然、平稳。';
      },
      statusIcon() {
        if (this.reportReady) return 'checkbox-filled';
        if (this.reportFailed) return 'info';
        return this.reportPending ? 'list' : 'heart-filled';
      },
      reportReady() {
        return this.apiMode && this.session?.reportStatus === 'REPORT_READY';
      },
      reportFailed() {
        return this.apiMode && this.session?.reportStatus === 'FETCH_FAILED';
      },
      reportPending() {
        return ['NOTICE_RECEIVED', 'FETCHING', 'FETCH_RETRY'].includes(this.session?.reportStatus);
      },
      tracking() {
        return this.session?.displayState === 'WAITING_NOTICE';
      },
      progressPercent() {
        const started = Number(this.session?.createdAt);
        if (!started) return 0;
        const elapsed = Math.max(0, this.tickNow - started);
        return Math.min(99, Math.floor((elapsed / ESTIMATED_DURATION_MS) * 100));
      },
      activeSession() {
        return this.session && !['STOPPED', 'FINISHED'].includes(this.session.lifecycleStatus)
          ? this.session
          : null;
      },
      activeStep() {
        if (this.reportReady || this.reportPending || this.reportFailed) return 2;
        return this.activeSession || this.session?.displayState === 'STOPPED' ? 1 : 0;
      },
      canStop() {
        return !!this.activeSession && !this.reportReady && !this.reportPending;
      },
      canStart() {
        return !this.reportPending && (!this.activeSession ||
          (this.session.startStatus !== 'STARTING' && this.session.lifecycleStatus !== 'STOP_REQUESTED'));
      },
    },
    methods: {
      go: goGuard,
      openReport() {
        if (this.reportReady) {
          this.go('device/report', { id: this.device.id, sessionId: this.session.sessionId });
        }
      },
      async load() {
        if (this.loading || this.busy) return;
        this.loading = true;
        try {
          const [device, rows] = await Promise.all([
            DeviceApi.get(this.deviceId),
            DeviceApi.history(this.deviceId),
          ]);
          if (this.visible) {
            this.device = mapDevice(device);
            this.session = rows[0] || null;
            this.error = '';
          }
        } catch (error) {
          if (this.visible) this.error = error?.message || '读取失败';
        } finally {
          this.loading = false;
          this.schedule();
        }
      },
      schedule() {
        clearTimeout(this.pollTimer);
        if (
          this.visible &&
          !this.loading &&
          !this.busy &&
          this.session &&
          this.session.reportStatus !== 'REPORT_READY' &&
          this.session.reportStatus !== 'FETCH_FAILED'
        )
          this.pollTimer = setTimeout(() => this.poll(), 3000);
      },
      async poll() {
        if (!this.visible || this.loading || this.busy || !this.session) return;
        const id = this.session.sessionId;
        try {
          const state = await DeviceApi.status(id);
          if (this.visible && !this.busy && this.session?.sessionId === id &&
              Number(state.version) >= Number(this.session.version)) {
            this.session = state;
            this.error = '';
          }
        } catch (error) {
          if (this.visible) this.error = error?.message || '检测状态读取失败';
        } finally {
          this.schedule();
        }
      },
      startTicker() {
        this.stopTicker();
        this.tickNow = Date.now();
        this.tickTimer = setInterval(() => {
          this.tickNow = Date.now();
        }, 1000);
      },
      stopTicker() {
        clearInterval(this.tickTimer);
        this.tickTimer = null;
      },
      async start() {
        if (!this.apiMode) {
          guardNotice('尚未连接设备', '当前为设计演示，没有发起检测。');
          return;
        }
        if (this.loading || this.busy || !this.canStart) return;
        const replaceSessionId = this.activeSession?.sessionId;
        this.requestId =
          this.requestId ||
          'quick-' + Date.now().toString(36) + '-' + Math.random().toString(36).slice(2);
        this.busy = true;
        this.error = '';
        try {
          this.session = await DeviceApi.start(this.deviceId, this.requestId, replaceSessionId);
          this.requestId = '';
        } catch (error) {
          this.error = error?.message || '启动结果待确认，请刷新后查看检测状态。';
        } finally {
          this.busy = false;
          this.schedule();
        }
      },
      async stop() {
        if (!this.apiMode) {
          guardNotice('没有正在进行的检测');
          return;
        }
        if (this.loading || this.busy || !this.session) return;
        this.busy = true;
        this.error = '';
        try {
          this.session = await DeviceApi.stop(this.session.sessionId, this.session.version);
        } catch (error) {
          this.error = error?.message || '停止结果待确认';
        } finally {
          this.busy = false;
          this.schedule();
        }
      },
      async retry() {
        if (this.loading || this.busy || !this.session) return;
        this.busy = true;
        try {
          this.session = await DeviceApi.retry(this.session.sessionId, this.session.version);
        } catch (error) {
          this.error = error?.message || '暂时无法重试';
        } finally {
          this.busy = false;
          this.schedule();
        }
      },
    },
  };
</script>
<style lang="scss">
  @import '@/sheep/guard/styles/page.scss';

  .qc-content { max-width: 480px; margin: 0 auto; padding: 16px 16px 28px; padding-bottom: calc(28px + env(safe-area-inset-bottom)); }
  .qc-hero, .qc-empty {
    padding: 20px 16px 24px;
    border: 1rpx solid #d7e5da;
    border-radius: 24px;
    background: #e9f3eb;
    background: linear-gradient(150deg, #e1eee4, #f5f8ef);
    text-align: center;
    display: flex;
    flex-direction: column;
    align-items: center;
  }
  .qc-empty { padding: 32px 18px; }
  .qc-device {
    display: flex;
    align-items: center;
    max-width: 100%;
    padding: 5px 10px;
    border-radius: 18px;
    background: #f7fbf7;
    font-size: 13px;
    line-height: 1.5;
  }
  .qc-device-name { margin-left: 6px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .qc-device-subject { flex-shrink: 0; max-width: 76px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; margin-left: 8px; padding-left: 8px; border-left: 1rpx solid #d7e5da; color: #526a5c; }
  .qc-emblem {
    width: 76px;
    height: 76px;
    margin: 22px 0 12px;
    border: 1rpx solid #cfe0d2;
    border-radius: 50%;
    background: #f9fcf8;
    display: flex;
    align-items: center;
    justify-content: center;
    box-shadow: 0 0 0 7px rgba(255, 255, 255, .42);
  }
  .qc-title { display: block; font-size: 24px; font-weight: 700; line-height: 1.35; }
  .qc-empty .qc-title { margin-top: 12px; font-size: 20px; }
  .qc-description { display: block; max-width: 280px; margin-top: 8px; font-size: 14px; line-height: 1.65; color: #4d6558; }
  .qc-preview { margin-top: 14px; padding: 3px 10px; border-radius: 12px; background: #f9fcf8; color: #385e4e; font-size: 13px; }
  .qc-progress { width: 100%; max-width: 220px; margin-top: 14px; }
  .qc-progress-value { display: block; margin-bottom: 6px; font-size: 24px; font-weight: 700; color: #246a54; font-variant-numeric: tabular-nums; }
  .qc-steps { display: flex; }
  .qc-step { flex: 1; min-width: 0; display: flex; flex-direction: column; align-items: center; color: #53675d; font-size: 13px; text-align: center; }
  .qc-step-dot {
    display: flex;
    width: 27px;
    height: 27px;
    align-items: center;
    justify-content: center;
    margin-bottom: 5px;
    border-radius: 50%;
    background: #eef2ed;
    color: #52665c;
    font-size: 12px;
  }
  .qc-step-done .qc-step-dot, .qc-step-current .qc-step-dot { background: #dcece0; color: #225c49; }
  .qc-step-current { color: #225c49; font-weight: 700; }
  .qc-alert { display: flex; align-items: flex-start; margin-top: 14px; padding: 10px 12px; border-radius: 12px; background: #fff3e6; color: #79502f; font-size: 14px; }
  .qc-alert text { flex: 1; margin-left: 7px; overflow-wrap: anywhere; }
  .qc-actions { margin-top: 16px; }
  .qc-page .qc-primary, .qc-page .qc-secondary {
    width: 100%;
    min-height: 48px;
    padding: 10px 14px;
    display: flex;
    align-items: center;
    justify-content: center;
    border-radius: 14px;
    line-height: 1.5;
  }
  .qc-page .qc-primary { background: #246a54; color: #fff; font-size: 16px; font-weight: 600; }
  .qc-primary .uni-icons { margin-left: 6px; }
  .qc-page .qc-secondary { margin-top: 8px; color: #315b49; font-size: 15px; }
  .qc-empty .qc-secondary { margin-top: 14px; }
  .qc-page button[disabled] { opacity: .58; }
</style>
