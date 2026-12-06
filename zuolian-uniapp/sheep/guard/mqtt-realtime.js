// 先补小程序缺失的全局（self/WebSocket/AbortController），再加载 mqtt——
// bundle 顶层初始化会解构 self/window 取 AbortController，不提前补齐会直接崩。
// navigator 崩点已由 mqtt.esm.js 内的守卫补丁根治（见下 ③），stub 仅作兜底。
import './mqtt-mp-polyfill';

// 项目内 vendored 副本（node_modules/mqtt/dist/mqtt.esm.js，字节一致）：
// ① 裸包名 import 'mqtt' 会被编译器归并进 common/vendor.js，且 vendor 的 require 被
// 强制排在 app.js 首位——polyfill 无论放 main.js 还是页面模块都晚于它执行，必然崩；
// ② 本地相对路径模块不走 vendor 归并，与本文件同链加载，上一行 polyfill 必先执行。
// ③ 副本内 1 处 browserify 环境模拟模块裸访问 navigator.language（无 typeof 守卫），
// polyfill 的 globalThis.navigator 注入在微信 devtools 实测不生效（新 bundle 已含
// stub 仍崩 language），已直接给副本打守卫补丁（与文件内其余 6 处守卫同形态，
// navigator 缺失时 LANG 取 undefined）。
// ④ 5.x 浏览器 bundle 以 window.document / WorkerGlobalScope / ReactNative 三检测判
// 环境，小程序三项全不中 → 被判为非浏览器 → wss 注册 Node 风格 streamBuilder，其中
// new 内置 ws 抛错 stub（"ws does not work in the browser"），polyfill 注入的全局
// WebSocket 根本走不到。connect options 传 forceNativeWebSocket: true 强制切
// browserStreamBuilder：其用全局 new WebSocket(url, ['mqtt'])（即 polyfill 适配器，
// onopen/onmessage 回调风格匹配），URL 保持 wss:// 不变（非 4.x 文档的 wxs 协议）；
// EMQX 官方文档路线是整体换 4.x 版本，本方案不换版本、零 vendor 改动。
// ⑤ forceNativeWebSocket 生效后 TA 用裸标识符 new WebSocket 建连——微信 appservice 沙箱里
// globalThis.WebSocket 属性注入对裸标识符不可见（同 navigator 第四轮现象），报 "WebSocket
// is not a constructor"。改走官方 createWebsocket 连接选项：闭包经 globalThis.UniWebSocketForMqtt
// 属性读取拿适配器（属性读取在沙箱里可靠，裸标识符解析不可靠），H5（polyfill 剔空）回退原生。
// 升级 mqtt 版本时重新拷贝该文件、同步本注释，并重打上述守卫补丁。
import mqtt from './mqtt.esm.js';

// MQTT 直连实时链路：小程序 -> APISIX /guard-mqtt/* (443 WSS) -> EMQX 8083 MQTT-over-WebSocket，
// 订阅 guard/realtime/v1/{deviceId}（QoS 0）。payload 与 IoT 推 Redis 频道 iot:registered-device:realtime:v1
// 的事件 JSON 同构，onData 直接透传给 applyRealtime；页面切换由 SHOPRO_GUARD_REALTIME_MQTT 控制。
// 接口与 home-realtime.js / realtime.js 完全同构：subscribeDevices/subscribeDevice + stop。
// 小程序全局适配（WebSocket 构造器等）见 mqtt-mp-polyfill.js，必须先于 mqtt 导入。

const TOPIC_PREFIX = 'guard/realtime/v1'; // 与 IoT EmqxRealtimePublisher 默认 topic-prefix 一致
const DEFAULT_MQTT_URL = 'wss://example.invalid/guard-mqtt/mqtt'; // 测试环境；生产换 env

function subscribeTopics(deviceIds, onData, onState) {
  const wanted = new Set((deviceIds || []).map(String));
  if (!wanted.size) {
    onState('');
    return () => {};
  }
  const url = import.meta.env.SHOPRO_GUARD_MQTT_URL || DEFAULT_MQTT_URL;
  if (!/^wss?:\/\//.test(url)) {
    onState('请配置实时服务地址');
    return () => {};
  }
  let stopped = false;
  const topics = [...wanted].map((id) => TOPIC_PREFIX + '/' + id);
  const client = mqtt.connect(url, {
    protocolVersion: 4, // EMQX MQTT-over-WebSocket，标准 3.1.1 子协议
    forceNativeWebSocket: true, // 见文件头 ④：强制 browserStreamBuilder，避开 Node 风格 ws 抛错 stub
    createWebsocket: (url, protocols) => {
      // ⑤ 见文件头 ⑤：TA 裸 new WebSocket 在微信沙箱解析不到注入的全局（not a constructor），
      // 经 createWebsocket 官方注入点直接返适配器实例；H5（polyfill 剔空）回退原生构造器。
      const Adapter = globalThis.UniWebSocketForMqtt;
      return typeof Adapter === 'function' ? new Adapter(url, protocols) : new WebSocket(url, protocols);
    },
    clean: true,
    keepalive: 60, // MQTT 层 PINGREQ 保活由 mqtt.js 自动发
    connectTimeout: 8000,
    reconnectPeriod: 5000, // 内置重连，断开后自动补订阅（resubscribe）
    resubscribe: true,
    clientId: 'guard-mp-' + Date.now().toString(36) + '-' + Math.random().toString(16).slice(2, 8),
  });
  client.on('connect', () => {
    if (stopped) return;
    onState('实时连接已建立');
    client.subscribe(topics, { qos: 0 });
  });
  client.on('reconnect', () => {
    if (!stopped) onState('连接已断开，正在重连');
  });
  client.on('error', () => {
    if (!stopped) onState('实时连接失败');
  });
  client.on('message', (topic, payload) => {
    if (stopped) return;
    const deviceId = String(topic || '')
      .split('/')
      .pop();
    if (!wanted.has(deviceId)) return;
    try {
      const event = JSON.parse(typeof payload === 'string' ? payload : payload.toString());
      if (String(event?.deviceId) === deviceId) onData(event);
    } catch (error) {
      onState('收到无法识别的数据');
    }
  });
  onState('正在连接实时数据');
  return () => {
    if (stopped) return;
    stopped = true;
    try {
      client.end(true);
    } catch (error) {}
  };
}

// 多设备入口：守护首页一次订阅全部可见设备（与 home-realtime.subscribeDevices 同构）
export function subscribeDevices(deviceIds, onData, onState) {
  return subscribeTopics(deviceIds, onData, onState);
}

// 单设备入口：设备详情页（与 realtime.subscribeDevice 同构）
export function subscribeDevice(deviceId, onData, onState) {
  return subscribeTopics([deviceId], onData, onState);
}
