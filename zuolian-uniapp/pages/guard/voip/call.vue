<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}" :title="peerName || '语音通话'">
    <view class="voip-call">
      <!-- 授权引导（NEED_AUTH 一次性；拒绝后留驻本页给「重新授权/暂不授权」出路，2026-12-02） -->
      <view v-if="stage === 'auth'" class="call-card auth-card">
        <view class="auth-avatar">{{ initial }}</view>
        <text class="auth-title">首次呼叫需授权</text>
        <text class="auth-text">在微信中授权「{{ peerName || '该设备' }}」呼叫我。授权仅一次，之后来电与微信电话一样提醒。</text>
        <button class="ss-reset-button auth-button" @tap="doAuth">{{ authRejected ? '重新授权' : '去授权' }}</button>
        <text v-if="authRejected" class="auth-skip" @tap="back">暂不授权</text>
      </view>

      <!-- 预检失败（超时可重试，2026-12-02） -->
      <view v-else-if="stage === 'blocked'" class="call-card">
        <text class="blocked-icon">!</text>
        <text class="blocked-text">{{ blockedText }}</text>
        <view class="blocked-actions">
          <button v-if="retryable" class="ss-reset-button retry-button" @tap="retryPrecheck">重试</button>
          <button class="ss-reset-button back-button" :class="{ 'ghost-button': retryable }" @tap="back">返回</button>
        </view>
      </view>

      <!-- 呼叫中（微信接通后切原生界面，此页只在接通前展示） -->
      <view v-else class="call-card calling-card">
        <view class="calling-avatar" :class="{ pulsing: stage === 'calling' }">{{ initial }}</view>
        <text class="calling-name">{{ peerName || '守护家人' }}</text>
        <text class="calling-status">{{ stageText }}</text>
        <view v-if="stage === 'checking'" class="checking-dots">
          <text class="dot"></text><text class="dot"></text><text class="dot"></text>
        </view>
        <button class="ss-reset-button cancel-button" @tap="cancelCall">取消</button>
      </view>
    </view>
  </s-layout>
</template>

<script setup>
  // 2026-11-23 微信硬件 VOIP · 呼叫中界面（04 交互设计 §2）。
  // 2026-12-02 三小项增补（06 稿 §三，对齐微信小程序设计指南 2.2/2.3 + 审核五态文案）：
  //   ① checking 加载动画 + precheck 8s 超时转 blocked 可重试；② 授权拒绝留驻授权页（重新授权/暂不授权）；
  //   ③ 呼叫文案两段（正在呼叫…→正在等待对方接听…）；B3 通话结束跳转页配置（voip/records）。
  // 流程：precheck（授权引导 / 预检失败 / 通过）→ startCall 上报 → 插件 callDevice → 微信原生界面接管。
  // 挂断/取消后上报事件（失败静默——服务端 60s 兜底闭合状态机），toast 时长后返回。
  // frame 私聊「+」面板 / 守护首页 / 通话记录「再次呼叫」三入口统一跳本页，避免流程重复实现。
  import { computed, onUnmounted, ref } from 'vue';
  import { onLoad } from '@dcloudio/uni-app';
  import $store from '@/sheep/store';
  import VoipApi from '@/sheep/api/guard/voip';
  import { isAvailable, requestAuth, callDevice, onCallEnd, applyEndPageConfig } from './voip-service';

  const hubDeviceId = ref('');
  const peerName = ref('');
  const sn = ref('');
  const callId = ref('');
  const stage = ref('checking'); // checking → auth → calling → connected → done | blocked
  const startAt = ref(0);
  const connectAt = ref(0);
  const authRejected = ref(false); // 授权被拒过：按钮变「重新授权」+ 出现「暂不授权」次链接
  const retryable = ref(false); // 预检超时：blocked 卡给「重试」出路
  const callingWaiting = ref(false); // 呼叫文案两段（五态口径：呼叫中→接通中）
  let offCallEnd = null;
  let waitTimer = null;

  const initial = computed(() => Array.from(peerName.value || '家')[0]);
  const stageText = computed(() => {
    if (stage.value === 'checking') return '正在检查…';
    if (stage.value === 'calling') return callingWaiting.value ? '正在等待对方接听…' : '正在呼叫…';
    if (stage.value === 'connected') return '通话中';
    return '';
  });
  const blockedText = computed(() => {
    if (retryable.value) return '网络较慢，请重试';
    return ({
      NOT_BOUND: '与该设备无绑定关系',
      DEVICE_NOT_REGISTERED: '设备暂未开通通话，请稍后再试',
      BUSY: '对方忙，通话进行中',
      DISABLED: '语音通话功能未开启',
    }[blockedReason.value] || '暂时无法呼叫');
  });
  const blockedReason = ref('');

  function back() { uni.navigateBack({ fail: () => uni.reLaunch({ url: '/pages/guard/home/index' }) }); }
  function toast(title) { uni.showToast({ icon: 'none', title }); }
  function clearWaitTimer() { if (waitTimer) { clearTimeout(waitTimer); waitTimer = null; } }

  function reportQuietly(event) {
    if (!callId.value) return;
    VoipApi.reportEvent(callId.value, event).catch(() => { /* 静默：服务端 60s 兜底闭合 */ });
  }

  // ---------- 预检 → 授权 → 发起 ----------
  function withTimeout(promise, ms) {
    promise.catch(() => {}); // 超时先行后，迟到的异常不再冒未处理告警
    return Promise.race([
      promise,
      new Promise((resolve, reject) => setTimeout(() => reject(new Error('TIMEOUT')), ms)),
    ]);
  }

  async function precheck() {
    if (!isAvailable()) { blockedReason.value = 'DISABLED'; stage.value = 'blocked'; toast('通话插件未接入'); return; }
    stage.value = 'checking';
    retryable.value = false;
    try {
      const result = await withTimeout(VoipApi.precheck(hubDeviceId.value), 8000);
      if (!result?.canCall) { blockedReason.value = result?.reason || ''; stage.value = 'blocked'; return; }
      if (result?.needAuth) { stage.value = 'auth'; return; }
      await proceed();
    } catch (e) {
      blockedReason.value = '';
      if (String(e?.message || '') === 'TIMEOUT') { retryable.value = true; stage.value = 'blocked'; return; }
      stage.value = 'blocked';
      toast(e?.message || '预检失败');
    }
  }

  function retryPrecheck() { precheck(); }

  async function doAuth() {
    try {
      const granted = await requestAuth();
      await VoipApi.reportAuth(hubDeviceId.value, Boolean(granted)).catch(() => {});
      if (!granted) { authRejected.value = true; toast('需授权后才能呼叫'); return; }
      await proceed();
    } catch (e) {
      authRejected.value = true;
      toast('授权未完成，请重试');
    }
  }

  async function proceed() {
    stage.value = 'calling';
    callingWaiting.value = false;
    try {
      const data = await VoipApi.startCall(hubDeviceId.value, 1);
      callId.value = data?.callId || '';
      startAt.value = Date.now();
    } catch (e) {
      if (String(e?.message || '').includes('忙')) { blockedReason.value = 'BUSY'; stage.value = 'blocked'; return; }
      toast(e?.message || '发起失败'); back(); return;
    }
    applyEndPageConfig(); // B3：通话结束跳转页 → voip/records（插件未接入时静默）
    waitTimer = setTimeout(() => { callingWaiting.value = true; }, 2500); // 兜底切「等待接听」文案
    try {
      await callDevice(sn.value);
      callingWaiting.value = true;
      clearWaitTimer();
    } catch (e) {
      clearWaitTimer();
      // 插件呼叫失败（含被叫拒接/超时）：上报取消闭合后返回
      reportQuietly('CANCELLED');
      toast('呼叫未接通');
      setTimeout(back, 600);
    }
  }

  function cancelCall() {
    reportQuietly('CANCELLED');
    setTimeout(back, 200);
  }

  function handleCallEnd() {
    if (stage.value === 'calling') { stage.value = 'connected'; connectAt.value = Date.now(); return; }
    finishCall();
  }
  function finishCall() {
    reportQuietly('HANGUP');
    const seconds = connectAt.value ? Math.max(1, Math.round((Date.now() - connectAt.value) / 1000)) : 0;
    stage.value = 'done';
    toast(seconds > 0 ? `通话 ${Math.floor(seconds / 60)}分${seconds % 60}秒` : '通话结束');
    setTimeout(back, 700);
  }

  onLoad((query) => {
    hubDeviceId.value = query.hubDeviceId ? String(query.hubDeviceId) : '';
    sn.value = query.sn ? String(query.sn) : '';
    try { peerName.value = query.peerName ? decodeURIComponent(query.peerName) : ''; }
    catch (e) { peerName.value = query.peerName || ''; }
    if (!hubDeviceId.value || !$store('user')?.isLogin) {
      toast('请先登录后再呼叫');
      setTimeout(back, 600);
      return;
    }
    offCallEnd = onCallEnd(handleCallEnd);
    precheck();
  });

  onUnmounted(() => { clearWaitTimer(); if (offCallEnd) offCallEnd(); });
</script>

<style scoped lang="scss">
  .voip-call { min-height: 100vh; display: flex; align-items: center; justify-content: center; padding: 40rpx; }
  .call-card {
    width: 100%; max-width: 640rpx; border-radius: 32rpx; background: #FFFFFF;
    box-shadow: 0 8rpx 40rpx rgba(35, 59, 50, 0.08); padding: 64rpx 48rpx;
    display: flex; flex-direction: column; align-items: center;
  }
  .calling-avatar, .auth-avatar {
    width: 160rpx; height: 160rpx; border-radius: 50%; background: #246A54; color: #FFFFFF;
    font-size: 64rpx; font-weight: 600; display: flex; align-items: center; justify-content: center;
  }
  .calling-avatar.pulsing { animation: pulse 1.6s ease-in-out infinite; }
  @keyframes pulse {
    0%, 100% { transform: scale(1); box-shadow: 0 0 0 0 rgba(36, 106, 84, 0.3); }
    50% { transform: scale(1.05); box-shadow: 0 0 0 24rpx rgba(36, 106, 84, 0); }
  }
  .calling-name { margin-top: 40rpx; font-size: 40rpx; color: #233B32; font-weight: 600; }
  .calling-status { margin-top: 16rpx; font-size: 26rpx; color: #6D7D74; }
  .cancel-button, .auth-button, .back-button {
    margin-top: 72rpx; width: 320rpx; height: 88rpx; border-radius: 44rpx;
    font-size: 30rpx; display: flex; align-items: center; justify-content: center;
  }
  .cancel-button { background: #F6F7F3; color: #233B32; border: 1px solid #DFE5E0; }
  .auth-button { background: #246A54; color: #FFFFFF; }
  .back-button { background: #246A54; color: #FFFFFF; width: 240rpx; }
  .auth-title { margin-top: 40rpx; font-size: 36rpx; color: #233B32; font-weight: 600; }
  .auth-text { margin-top: 24rpx; font-size: 26rpx; color: #6D7D74; line-height: 1.7; text-align: center; }
  .auth-skip { margin-top: 32rpx; font-size: 26rpx; color: #6D7D74; text-decoration: underline; padding: 12rpx 24rpx; }
  .checking-dots { margin-top: 16rpx; display: flex; gap: 12rpx; }
  .checking-dots .dot {
    width: 12rpx; height: 12rpx; border-radius: 50%; background: #6D7D74;
    animation: dotBlink 1.2s ease-in-out infinite;
  }
  .checking-dots .dot:nth-child(2) { animation-delay: 0.2s; }
  .checking-dots .dot:nth-child(3) { animation-delay: 0.4s; }
  @keyframes dotBlink { 0%, 100% { opacity: 0.25; transform: scale(0.8); } 50% { opacity: 1; transform: scale(1); } }
  .blocked-actions { margin-top: 72rpx; width: 100%; display: flex; gap: 24rpx; justify-content: center; }
  .blocked-actions .back-button, .blocked-actions .retry-button { margin-top: 0; }
  .retry-button {
    background: #246A54; color: #FFFFFF; width: 240rpx; height: 88rpx; border-radius: 44rpx;
    font-size: 30rpx; display: flex; align-items: center; justify-content: center;
  }
  .back-button.ghost-button { background: #F6F7F3; color: #233B32; border: 1px solid #DFE5E0; }
  .blocked-icon {
    width: 120rpx; height: 120rpx; border-radius: 50%; background: #F6F7F3; color: #6D7D74;
    font-size: 56rpx; font-weight: 600; display: flex; align-items: center; justify-content: center;
  }
  .blocked-text { margin-top: 40rpx; font-size: 30rpx; color: #233B32; }
</style>
