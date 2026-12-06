// 微信小程序运行时无 self/window/AbortController/WebSocket 构造器，mqtt.js bundle 顶层初始化会
// 解构 self 取 AbortController，不补齐会崩掉整个 app（详见 sheep/guard/mqtt-mp-polyfill.js 头注释）。
// 注：实测编译器会把 common/vendor.js 的 require 强制排在 app.js 首位，本 import 实际排在其后，
// 单靠这里抢不到时序；真正的时序保障在 sheep/guard/mqtt-realtime.js —— 它改用本地 vendored 副本
// ./mqtt.esm.js（不走 vendor 归并），polyfill 与 mqtt 同一条 require 链、必先执行。本 import 保留
// 作尽早兜底，幂等无害。
import './sheep/guard/mqtt-mp-polyfill';
import App from './App';
import { createSSRApp } from 'vue';
import { setupPinia } from './sheep/store';

export function createApp() {
  const app = createSSRApp(App);

  setupPinia(app);

  return {
    app,
  };
}
