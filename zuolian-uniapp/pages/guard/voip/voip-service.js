// 2026-11-23 微信硬件 VOIP 通话插件封装（设备直连安卓 WMPF）。
// 2026-12-02 增补：B5 miniprogramState 版本防呆（envVersion 自动映射）；B3 通话结束跳转页配置（voip/records）。
// 作用：隔离 wx 原生 requirePlugin 调用——后台未添加「VOIP 通话」插件（wxf830863afde621eb）或
// manifest 未声明时优雅降级（返回 unavailable），页面统一提示，不影响家书等其他功能。
// 前置（见 IM/小程序.md A1/A2/B1）：
//   1. 小程序管理后台「设置→第三方设置→插件管理」添加「VOIP 通话」插件；
//   2. manifest.json mp-weixin 节点声明（见下方说明）——后台未加插件前声明会导致构建失败，
//      因此暂留注释，后台添加后打开：
//        "mp-weixin": { "plugins": { "wmpfVoip": { "version": "latest", "provider": "wxf830863afde621eb" } } }
//   3. 真机调试（开发者工具不支持 VOIP）；接听拉起开发版：initByCaller({miniprogramState:'developer'})。
// 插件 API 名以官方 voip-plugin 文档为准，此处以 try/catch 包裹全部调用。

let cachedPlugin = null;
let pluginChecked = false;

function plugin() {
  if (pluginChecked) return cachedPlugin;
  pluginChecked = true;
  try {
    // eslint-disable-next-line no-undef
    cachedPlugin = requirePlugin('wmpfVoip') || null;
  } catch (e) {
    cachedPlugin = null;
  }
  return cachedPlugin;
}

// 插件是否可用（不可用时页面 toast「通话插件未接入」）
export function isAvailable() {
  return Boolean(plugin());
}

// 用户授权（voip/auth：微信统一授权弹窗）。resolve(true/false)；插件不可用 reject。
export function requestAuth() {
  const p = plugin();
  if (!p) return Promise.reject(new Error('VOIP 插件未接入'));
  return new Promise((resolve, reject) => {
    try {
      p.auth({
        success: (res) => resolve(res),
        fail: (err) => reject(err),
      });
    } catch (e) {
      reject(e);
    }
  });
}

// B5（2026-12-02）：miniprogramState 按 wx.getAccountInfoSync().miniProgram.envVersion 自动映射，
// 防上线忘切 formal（开发者工具/开发版=developer、体验版=trial、正式版=formal）；取不到时保守 developer。
function currentMiniprogramState() {
  try {
    // eslint-disable-next-line no-undef
    const env = wx.getAccountInfoSync().miniProgram.envVersion;
    if (env === 'release') return 'formal';
    if (env === 'trial') return 'trial';
    return 'developer';
  } catch (e) {
    return 'developer';
  }
}

// B3（2026-12-02 用户拍板）：通话结束跳转页配 voip/records（使用手册 FAQ 4.2 / 插件文档 4.2
// 「自定义通话结束跳转页」——结束页「关闭」不能直接关小程序）。插件未接入时静默跳过；
// setter 方法名以官方 voip-plugin 文档 4.2 为准，插件接入联调时（小程序.md B2）核对修正此处候选名。
export function applyEndPageConfig() {
  const p = plugin();
  if (!p) return false;
  const page = '/pages/guard/voip/records';
  const setters = ['setEndPage', 'setEndPagePath', 'configEndPage'];
  for (const name of setters) {
    try {
      if (typeof p[name] === 'function') {
        p[name]({ url: page, path: page });
        return true;
      }
    } catch (e) {
      /* 试下一个候选名 */
    }
  }
  return false;
}

// 手机呼叫设备（voip/call-wmpf 流程）。入参 deviceId 为 wecooper 注册的 sn（XXSH 编号）。
export function callDevice(sn) {
  const p = plugin();
  if (!p) return Promise.reject(new Error('VOIP 插件未接入'));
  return new Promise((resolve, reject) => {
    try {
      p.call({
        deviceId: sn,
        // B5：被叫（运行 WMPF 的设备）按当前小程序版本拉起对应环境，防上线遗漏
        miniprogramState: currentMiniprogramState(),
        success: (res) => resolve(res),
        fail: (err) => reject(err),
      });
    } catch (e) {
      reject(e);
    }
  });
}

// 通话结束回调注册（插件回调时序以真机为准；上报失败静默，服务端 60s 兜底闭合）
export function onCallEnd(handler) {
  const p = plugin();
  if (!p || typeof p.onCallEnd !== 'function') return () => {};
  try {
    p.onCallEnd(handler);
    return () => { try { p.offCallEnd && p.offCallEnd(handler); } catch (e) { /* ignore */ } };
  } catch (e) {
    return () => {};
  }
}
