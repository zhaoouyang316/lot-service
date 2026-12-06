/* Independent LiveKit H5 proof of concept. Login credentials never enter this page. */
(() => {
  'use strict';
  const $ = (id) => document.getElementById(id);
  const entries = [];
  let connection, room, expiryTimer, clock, startedAt, disposed = false, connecting = false;
  const log = (event, data = {}) => {
    // Never log JWTs, launch tickets, SDP, full URLs or microphone contents.
    const row = `${new Date().toISOString()} [call] ${event} ${JSON.stringify(data)}`;
    entries.push(row); if (entries.length > 100) entries.shift();
    $('log').textContent = entries.join('\n'); console.info(row);
  };
  const fail = (message) => { $('error').hidden = false; $('error').textContent = message; };
  const status = (message) => { $('status').textContent = message; };
  const updatePeer = () => {
    if (!room) return;
    const present = room.remoteParticipants.size > 0;
    status(present ? '对方已接入，请确认双方都能听到声音' : '已加入，等待对方接听');
    if (present && !startedAt) startedAt = Date.now();
    if (!present) $('remote').textContent = '等待接入';
  };
  async function copy(text) {
    try { await navigator.clipboard.writeText(text); }
    catch { window.prompt('长按复制以下内容', text); }
  }
  function friendlyError(error) {
    if (error.name === 'NotAllowedError' || error.name === 'PermissionDeniedError') return '麦克风被拒绝或当前内嵌网页不支持授权。请检查系统权限，并尝试在手机浏览器中对照测试。';
    if (error.name === 'NotFoundError') return '未找到可用麦克风，请检查设备。';
    if (error.name === 'NotReadableError') return '麦克风正在被其他应用占用，请结束录音或其他通话后重试。';
    return '连接失败：' + (error.message || '请检查网络、LiveKit服务和媒体端口');
  }
  async function stop(message = '通话已结束') {
    disposed = true;
    clearInterval(clock); clearTimeout(expiryTimer);
    const old = room; room = null;
    if (old) await old.disconnect();
    $('audio').replaceChildren(); $('controls').hidden = true; $('play').hidden = true;
    $('start').hidden = true; $('mic').textContent = '已关闭'; $('remote').textContent = '已断开';
    status(message); log('ended');
    connection = null;
  }
  async function start() {
    if (disposed || connecting || !connection) return;
    connecting = true; $('start').disabled = true; $('error').hidden = true;
    let localTrack;
    try {
      // Must originate from user gesture; only request audio. Never silently degrade to listen-only.
      localTrack = await LivekitClient.createLocalAudioTrack({ echoCancellation: true, noiseSuppression: true, autoGainControl: true });
      if (disposed) { localTrack.stop(); return; }
      $('mic').textContent = '已授权'; log('microphone-ready');
      room = new LivekitClient.Room({ disconnectOnPageLeave: true });
      const active = room;
      active.on(LivekitClient.RoomEvent.TrackSubscribed, (track) => {
        if (room !== active || disposed || track.kind !== LivekitClient.Track.Kind.Audio) return;
        const audio = track.attach(); audio.autoplay = true; audio.setAttribute('playsinline', ''); $('audio').append(audio);
        audio.play().catch(() => { $('play').hidden = false; log('playback-gesture-required'); });
        $('remote').textContent = '已收到音轨'; log('remote-audio-subscribed');
      });
      active.on(LivekitClient.RoomEvent.TrackUnsubscribed, (track) => { track.detach().forEach((el) => el.remove()); });
      active.on(LivekitClient.RoomEvent.ParticipantConnected, () => { log('peer-connected'); updatePeer(); });
      active.on(LivekitClient.RoomEvent.ParticipantDisconnected, () => { log('peer-disconnected'); updatePeer(); });
      active.on(LivekitClient.RoomEvent.Reconnecting, () => { status('网络波动，正在重连…'); log('reconnecting'); });
      active.on(LivekitClient.RoomEvent.Reconnected, () => { log('reconnected'); updatePeer(); });
      active.on(LivekitClient.RoomEvent.AudioPlaybackStatusChanged, () => { $('play').hidden = active.canPlaybackAudio; });
      active.on(LivekitClient.RoomEvent.Disconnected, (reason) => { if (!disposed) void stop('连接已断开，请返回重新发起'); log('disconnected', { reason }); });
      status('正在连接…'); log('connect-start');
      await active.connect(connection.livekitUrl, connection.token);
      if (disposed || room !== active) { localTrack.stop(); await active.disconnect(); return; }
      await active.localParticipant.publishTrack(localTrack);
      if (disposed) { localTrack.stop(); return; }
      log('audio-published'); $('mic').textContent = '正在发送';
      $('start').hidden = true; $('controls').hidden = false; updatePeer();
      clock = setInterval(() => {
        if (startedAt) { const seconds = Math.floor((Date.now() - startedAt) / 1000); $('duration').textContent = `${Math.floor(seconds / 60)}分${String(seconds % 60).padStart(2, '0')}秒`; }
      }, 1000);
    } catch (error) {
      localTrack?.stop();
      const old = room; room = null;
      if (old) { old.removeAllListeners(); await old.disconnect(); }
      log('failed', { name: error.name, code: error.code });
      fail(friendlyError(error)); status('暂未接通'); $('mic').textContent = '未发送';
      $('start').disabled = disposed;
    } finally { connecting = false; }
  }
  $('start').onclick = start;
  $('end').onclick = () => void stop();
  $('mute').onclick = async () => {
    const active = room; if (!active) return;
    $('mute').disabled = true;
    try {
      const enable = !active.localParticipant.isMicrophoneEnabled;
      await active.localParticipant.setMicrophoneEnabled(enable);
      $('mute').textContent = enable ? '关闭麦克风' : '开启麦克风';
      $('mute').setAttribute('aria-pressed', String(!enable)); $('mic').textContent = enable ? '正在发送' : '已静音';
    } catch (error) { fail(friendlyError(error)); } finally { $('mute').disabled = false; }
  };
  $('play').onclick = async () => {
    try { await room?.startAudio(); } catch { fail('声音播放仍受限制，请检查系统音量和设备权限'); }
  };
  $('copy-log').onclick = () => copy(entries.join('\n'));
  $('copy').onclick = () => copy(connection?.roomCode || '');
  window.addEventListener('pagehide', () => { void stop(); });
  document.addEventListener('visibilitychange', () => log('visibility', { hidden: document.hidden }));
  async function init() {
    const ticket = new URLSearchParams(location.hash.slice(1)).get('ticket');
    history.replaceState(null, '', location.pathname);
    const supported = window.isSecureContext && !!navigator.mediaDevices?.getUserMedia && !!window.RTCPeerConnection;
    $('capability').textContent = supported ? '基础能力可用' : '当前环境不支持';
    log('environment', { secure: window.isSecureContext, getUserMedia: !!navigator.mediaDevices?.getUserMedia, rtc: !!window.RTCPeerConnection });
    if (!ticket) { status('请从小程序或后台IM打开'); fail('本页面需要临时通话凭证，不支持直接刷新或使用旧链接。'); return; }
    if (!supported || !window.LivekitClient) { status('当前环境暂不支持通话'); fail('未能使用麦克风或WebRTC，请将诊断日志提供给开发人员。'); return; }
    try {
      const abort = new AbortController(); const timeout = setTimeout(() => abort.abort(), 12000);
      let response;
      try { response = await fetch('/app-api/im/rtc/h5-test/redeem', { method: 'POST', credentials: 'omit', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ ticket }), signal: abort.signal }); }
      finally { clearTimeout(timeout); }
      if (!response.ok) throw new Error(`接口HTTP ${response.status}`);
      const result = await response.json();
      if (result.code !== 0 || !result.data?.token) throw new Error(result.msg || '无法取得通话凭证');
      if (disposed) return;
      connection = result.data; $('room-code').textContent = connection.roomCode; $('invite').hidden = false;
      const remaining = connection.expiresAt * 1000 - Date.now();
      if (remaining <= 0) throw new Error('通话已过期，请返回重新发起');
      expiryTimer = setTimeout(() => void stop('测试通话已到10分钟上限'), remaining);
      status('准备就绪，请点击下方按钮'); $('start').disabled = false; log('ticket-redeemed');
    } catch (error) { status('准备失败'); fail(error.message || '无法连接通话服务'); log('prepare-failed', { name: error.name }); }
  }
  void init();
})();
