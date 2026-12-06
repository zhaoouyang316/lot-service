// #ifndef H5
// 小程序/App 运行时全局补齐，必须在 `import mqtt` 之前引入（ESM 模块图先初始化本模块）。
// mqtt.js 浏览器构建内嵌的 abort-controller shim 在模块初始化时执行：
//   var {AbortController, AbortSignal} = typeof self<"u" ? self : typeof window<"u" ? window : void 0;
// 小程序里 self/window 都不存在 → 解构 undefined → "Cannot read properties of undefined
// (reading 'AbortController')"，且发生在 bundle 顶层，会把整个 app.js 打崩（页面/组件全部
// 注册失败）。另有模块初始化时裸访问 navigator.language（无 typeof 守卫）→ "Cannot read
// properties of undefined (reading 'language')"。所以这里要在 mqtt bundle 初始化前把
// self、navigator、AbortController/AbortSignal、WebSocket 全局一次补齐；H5 有原生实现，
// 条件编译整块剔除。

// 1) WebSocket：mqtt.js 判非浏览器时 wss 走 Node 风格 streamBuilder（new 内置 ws 抛错
// stub）；connect 传 forceNativeWebSocket: true（mqtt-realtime.js）后切
// browserStreamBuilder：全局 new WebSocket(url, ['mqtt']) 并挂 onopen/onmessage 回调，
// 与本适配器形态一致。OPEN 常量与 bufferedAmount 是该路径内部判连接态/背压要读的字段。
class UniWebSocketForMqtt {
  constructor(url, protocols) {
    this.binaryType = 'arraybuffer';
    this.readyState = 0; // CONNECTING
    this.bufferedAmount = 0; // uni task 无此字段；恒 0 表示不做发送背压（mqtt.js 侧已序列化写入）
    this.task = uni.connectSocket({
      url,
      protocols: Array.isArray(protocols) ? protocols : protocols ? [protocols] : [],
      complete() {},
    });
    this.task.onOpen(() => {
      if (this.readyState === 2) {
        this.closeTask();
        return;
      }
      if (this.readyState !== 0) return;
      this.readyState = 1;
      if (this.onopen) this.onopen();
    });
    this.task.onMessage((res) => {
      if (this.readyState !== 1) return;
      if (this.onmessage) this.onmessage({ data: res.data });
    });
    this.task.onClose(() => this.finishClose());
    this.task.onError((err) => {
      if (this.readyState === 3) return;
      if (this.readyState === 2) {
        this.finishClose();
        return;
      }
      this.readyState = 3;
      if (this.onerror) this.onerror(err);
    });
  }
  send(data) {
    if (typeof data === 'string' || data instanceof ArrayBuffer) {
      this.task.send({ data });
      return;
    }
    // mqtt.js 发出的 Buffer/Uint8Array 视图需拷贝成纯 ArrayBuffer（微信 task.send 只收 string|ArrayBuffer）
    this.task.send({ data: data.buffer.slice(data.byteOffset, data.byteOffset + data.byteLength) });
  }
  close() {
    const state = this.readyState;
    if (state === 2 || state === 3) return;
    this.readyState = 2;
    if (state === 1) this.closeTask();
  }
  closeTask() {
    try {
      this.task.close({ fail: () => this.finishClose() });
    } catch (error) {
      this.finishClose();
    }
  }
  finishClose() {
    if (this.readyState === 3) return;
    this.readyState = 3;
    if (this.onclose) this.onclose();
  }
}
// 标准 WebSocket 常量：browserStreamBuilder 用 u.readyState === u.OPEN 判已连接；
// 缺省时 undefined 比较恒 false，恒走「未连接」分支（行为正确但语义不全），补齐标准值。
UniWebSocketForMqtt.CONNECTING = 0;
UniWebSocketForMqtt.OPEN = 1;
UniWebSocketForMqtt.CLOSING = 2;
UniWebSocketForMqtt.CLOSED = 3;
// 双保险挂法：① globalThis.WebSocket 按「不是可 new 的构造器」判定覆盖（undefined 或微信残留
// 非构造器形态都覆盖；裸标识符能否解析到它取决于沙箱，不作依赖）；② 自定义属性
// globalThis.UniWebSocketForMqtt 不与微信预占名冲突，专供 mqtt-realtime.js 的
// createWebsocket 闭包经属性读取取用（属性读写可靠，裸标识符解析不可靠——第五/六轮实测）。
if (typeof globalThis.WebSocket !== 'function') globalThis.WebSocket = UniWebSocketForMqtt;
globalThis.UniWebSocketForMqtt = UniWebSocketForMqtt;

// 2) self：abort-controller shim 解构的第一候选（真浏览器 self === window）。
if (typeof globalThis.self === 'undefined') globalThis.self = globalThis;

// 2b) navigator：bundle 里个别模块（browserify 的 Node 环境模拟）初始化时裸访问
// navigator.language（其余 navigator 引用均有 typeof 守卫），微信无 navigator → 页面加载即崩
// "Cannot read properties of undefined (reading 'language')"。补最小 stub，字段取值避开
// edge/trident/firefox/electron/ReactNative 特征，不干扰 bundle 内的浏览器/宿主探测。
if (typeof globalThis.navigator === 'undefined') {
  globalThis.navigator = {
    language: 'zh-CN',
    userAgent: 'Mozilla/5.0 (compatible; WeChat MiniProgram)',
    product: 'WeChatMiniProgram',
  };
}

// 3) AbortController/AbortSignal 最小 polyfill：微信小程序不提供这两个 Web API。
// mqtt.js 只用 signal 的 aborted/reason/addEventListener/removeEventListener/onabort
// 与 controller.abort()（流销毁时的中断传播），以下实现足够且不影响其他代码。
if (typeof globalThis.AbortController === 'undefined') {
  class AbortSignalShim {
    constructor() {
      this._onabort = [];
      this.onabort = null;
      this.aborted = false;
      this.reason = undefined;
    }
    addEventListener(type, handler) {
      if (typeof handler === 'function') this._onabort.push(handler);
    }
    removeEventListener(type, handler) {
      const index = this._onabort.indexOf(handler);
      if (index >= 0) this._onabort.splice(index, 1);
    }
  }
  class AbortControllerShim {
    constructor() {
      this.signal = new AbortSignalShim();
    }
    abort(reason) {
      if (this.signal.aborted) return;
      this.signal.reason = reason;
      this.signal.aborted = true;
      const handlers = this.signal._onabort.slice();
      this.signal._onabort = [];
      for (const handler of handlers) handler(reason);
      if (typeof this.signal.onabort === 'function') this.signal.onabort(reason);
    }
  }
  globalThis.AbortSignal = AbortSignalShim;
  globalThis.AbortController = AbortControllerShim;
}
// #endif
