// ============ 厂商 ws 工程 utils/bleManager.js 原样拷贝（2026-11-25）============
// 来源：C:\Users\Kaka\Documents\Obsidian Vault\raw\sources\需求文档\小享守护\维森感知\ws\utils\bleManager.js
// 未经任何修改（仅此注释）。扫描过滤、连接（10s 超时 + Android MTU 256）、特征选择
// （services[0] 首个 write/notify）、hex 流重组（无 CRC 校验）——厂商方案的权威行为。
import * as ble from './ble.js'
import { ab2hex, hex2ArrayBuffer } from './command.js'

const stateListeners = new Set()
const frameListeners = new Set()

let state = {
  connected: false,
  connecting: false,
  deviceId: '',
  serviceId: '',
  writeChar: '',
  notifyChar: '',
  deviceName: '',
  scanning: false,
  devices: []
}

let recvBuf = ''
let wxBound = false
let connectTimer = null

// ---------- 10 位纯数字 SN 提取 ----------
function extractSn(name) {
  if (!name) return null
  const m = name.match(/\d{10}/)
  return m ? m[0] : null
}

function notify() {
  const snap = { ...state, devices: state.devices.slice() }
  stateListeners.forEach(fn => fn(snap))
}

function dispatch(hex) {
  frameListeners.forEach(fn => fn(hex))
}

export function subscribe(fn) {
  stateListeners.add(fn)
  fn({ ...state, devices: state.devices.slice() })
  return () => stateListeners.delete(fn)
}

export function onFrame(fn) {
  frameListeners.add(fn)
  return () => frameListeners.delete(fn)
}

export function getState() { return { ...state } }

// ---------- 扫描 ----------
export async function startScan() {
  if (state.scanning) return
  state.devices = []
  state.scanning = true
  notify()

  await ble.openAdapter()

  wx.onBluetoothDeviceFound((res) => {
    let changed = false
    for (const dev of res.devices) {
      const name = dev.name || dev.localName
      if (!name) continue

      // ★ 过滤：名字里必须包含 10 位纯数字
      const sn = extractSn(name)
      if (!sn) continue

      const idx = state.devices.findIndex(d => d.deviceId === dev.deviceId)
      const item = {
        deviceId: dev.deviceId,
        name,
        sn,                       // 单独存 SN，方便展示
        RSSI: dev.RSSI || 0
      }
      if (idx === -1) {
        state.devices.push(item)
        changed = true
      } else {
        state.devices[idx].RSSI = item.RSSI
        changed = true
      }
    }
    if (changed) notify()
  })

  await ble.startDiscovery()
}

export function stopScan() {
  try { ble.stopDiscovery() } catch (e) {}
  state.scanning = false
  notify()
}

// ---------- 连接（带超时 + 可取消） ----------
export async function connect(deviceId, timeoutMs = 10000) {
  if (state.connecting) return
  if (state.connected) await disconnect()

  try { ble.stopDiscovery() } catch (e) {}
  state.scanning = false
  state.connecting = true
  state.deviceId = deviceId
  const found = state.devices.find(d => d.deviceId === deviceId)
  state.deviceName = found ? found.name : deviceId.slice(0, 10)
  notify()

  try {
    // 连接超时保护
    await Promise.race([
      ble.connect(deviceId),
      new Promise((_, reject) => {
        connectTimer = setTimeout(() => reject(new Error('连接超时')), timeoutMs)
      })
    ])
    if (connectTimer) { clearTimeout(connectTimer); connectTimer = null }

    // 安卓主动协商 MTU
    const sys = wx.getSystemInfoSync()
    if (sys.platform === 'android') {
      try {
        await new Promise((resolve, reject) => {
          wx.setBLEMTU({ deviceId, mtu: 256, success: resolve, fail: reject })
        })
      } catch (e) {}
    }

    const sRes = await ble.getServices(deviceId)
    const serviceId = sRes.services[0].uuid
    const cRes = await ble.getCharacteristics(deviceId, serviceId)

    let writeChar = null, notifyChar = null
    for (const c of cRes.characteristics) {
      if (!writeChar && (c.properties.write || c.properties.writeWithoutResponse)) {
        writeChar = c.uuid
      }
      if (!notifyChar && (c.properties.notify || c.properties.indicate)) {
        notifyChar = c.uuid
      }
    }
    if (!writeChar) writeChar = cRes.characteristics[0].uuid
    if (!notifyChar) notifyChar = cRes.characteristics[0].uuid

    await ble.enableNotify(deviceId, serviceId, notifyChar)

    state.connected = true
    state.connecting = false
    state.serviceId = serviceId
    state.writeChar = writeChar
    state.notifyChar = notifyChar
    notify()

    bindWxListeners()
    return getState()
  } catch (err) {
    // ★ 任何失败都清空状态
    if (connectTimer) { clearTimeout(connectTimer); connectTimer = null }
    try { ble.close(deviceId) } catch (e) {}
    state.connected = false
    state.connecting = false
    state.deviceId = ''
    state.serviceId = ''
    state.writeChar = ''
    state.notifyChar = ''
    state.deviceName = ''
    notify()
    throw err
  }
}

// ★ 取消正在进行的连接
export function cancelConnect() {
  if (connectTimer) { clearTimeout(connectTimer); connectTimer = null }
  if (state.deviceId) {
    try { ble.close(state.deviceId) } catch (e) {}
  }
  state.connected = false
  state.connecting = false
  state.deviceId = ''
  state.serviceId = ''
  state.writeChar = ''
  state.notifyChar = ''
  state.deviceName = ''
  notify()
}

function bindWxListeners() {
  if (wxBound) return
  wxBound = true

  recvBuf = ''

  wx.onBLECharacteristicValueChange((res) => {
    recvBuf += ab2hex(res.value)
    while (recvBuf.length >= 8) {
      const i = recvBuf.indexOf('a66a')
      if (i < 0) { recvBuf = ''; break }
      if (i > 0) recvBuf = recvBuf.slice(i)
      if (recvBuf.length < 8) break
      const len = parseInt(recvBuf.substr(4, 4), 16)
      const total = (4 + len) * 2
      if (recvBuf.length < total) break
      const frame = recvBuf.slice(0, total)
      recvBuf = recvBuf.slice(total)
      dispatch(frame)
    }
  })

  wx.onBLEConnectionStateChange((res) => {
    if (res.deviceId === state.deviceId && !res.connected) {
      state.connected = false
      state.connecting = false
      state.deviceId = ''
      state.serviceId = ''
      state.writeChar = ''
      state.notifyChar = ''
      state.deviceName = ''
      notify()
    }
  })
}

// ---------- 发送 ----------
export async function write(hexStr) {
  if (!state.connected) throw new Error('未连接设备')
  return ble.writeValue(
    state.deviceId,
    state.serviceId,
    state.writeChar,
    hex2ArrayBuffer(hexStr)
  )
}

// ---------- 断开 ----------
export async function disconnect() {
  if (connectTimer) { clearTimeout(connectTimer); connectTimer = null }
  if (state.deviceId) {
    try { ble.close(state.deviceId) } catch (e) {}
  }
  state.connected = false
  state.connecting = false
  state.deviceId = ''
  state.serviceId = ''
  state.writeChar = ''
  state.notifyChar = ''
  state.deviceName = ''
  notify()
}
