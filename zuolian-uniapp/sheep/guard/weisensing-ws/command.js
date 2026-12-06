// ============ 厂商 ws 工程 utils/command.js 原样拷贝（2026-11-25）============
// 来源：C:\Users\Kaka\Documents\Obsidian Vault\raw\sources\需求文档\小享守护\维森感知\ws\utils\command.js
// 未经任何修改，作为厂商方案 A/B 对照的权威实现。配网只用到其中一小部分
// （UC/MAT 常量、packFrame、cmdWifi、cmdSetServerA、parseFrame、decodeWifiAck、
//  decodeServerAck、hex2ArrayBuffer、ab2hex），其余命令随文件一并保留。
import { crc16usb } from './crc.js'

export const UC = {
  GET_4G_ICCID:  0x80,
  SET_SERIAL:    0x81,
  SET_PROD_DATE: 0x82,
  PRINT_INFO:    0x85,
  UP_SLEEP:      0x86,
  UP_SLEEP_PKG:  0x87,
  WIFI_SSID:     0x88,
  SET_SERVER:    0x89,
  DRAW_SIGNAL:   0x8B,
  UPGRADE:       0x8D,
  UPDATE_TAG:    0x8E,
  UP_LOG:        0x8F,
  UP_LOG_STATE:  0x90,
  GET_SETTING:   0x94,
  SOS_CLEAR:     0x95,
  SET_TUYA_ID:   0x96,
  SET_TUYA_SEC:  0x97,
  REBOOT:        0x98,
  SET_MSG_MODE:  0x9B,
  AUTH_BP:       0x9D,
  AUTH_SLEEP:    0xA1,
  SET_WIFI_IP:   0xA2,
  GET_TIME:      0xA3,
  SET_TIME:      0xA4
}

export const MAT = {
  ICCID:         0x20,
  SERIAL_ACK:    0x21,
  PROD_DATE_ACK: 0x22,
  BODY_INFO:     0x25,
  SLEEP_SUM:     0x26,
  SLEEP_DATA:    0x27,
  WIFI_ACK:      0x28,
  SERVER_ACK:    0x29,
  DRAW_SIGNAL:   0x2B,
  UPDATE_ACK:    0x2D,
  LOG_ACK:       0x2F,
  LOG_STATE:     0x30,
  PRINT_SETTING: 0x34,
  SOS_KEY:       0x35,
  TUYA_ID_ACK:   0x36,
  TUYA_SEC_ACK:  0x37,
  WIFI_IP_ACK:   0x38,
  AUTH_BP_ACK:   0x39,
  AUTH_SLEEP_ACK:0x3A,
  TIME_ACK:      0x3C
}

export function strToHex(s) {
  let out = ''
  for (let i = 0; i < s.length; i++) out += s.charCodeAt(i).toString(16).padStart(2, '0')
  return out
}
export function u32ToHex(n) { return (n >>> 0).toString(16).padStart(8, '0') }

export function packFrame(cmd, dataHex = '') {
  const cmdHex = cmd.toString(16).padStart(2, '0')
  const body = cmdHex + dataHex
  const len = (body.length / 2 + 2).toString(16).padStart(4, '0')
  return ('a66a' + len + body + crc16usb(body)).toUpperCase()
}

// ============ 上位机 → 设备 ============
export function cmdWifi(ssid, pass) {
  const data = strToHex(ssid) + '00' + '3b' + strToHex(pass) + '00'
  return packFrame(UC.WIFI_SSID, data)
}
export function cmdDrawOn()  { return packFrame(UC.DRAW_SIGNAL, '01') }
export function cmdDrawOff() { return packFrame(UC.DRAW_SIGNAL, '00') }
export function cmdBodyOn()  { return packFrame(UC.PRINT_INFO, '01') }
export function cmdBodyOff() { return packFrame(UC.PRINT_INFO, '00') }
export function cmdReboot()  { return packFrame(UC.REBOOT) }
export function cmdGetSetting() { return packFrame(UC.GET_SETTING) }
export function cmdSosClear()   { return packFrame(UC.SOS_CLEAR) }
export function cmdGetTime()    { return packFrame(UC.GET_TIME) }
export function cmdSetTime(tsSec) { return packFrame(UC.SET_TIME, u32ToHex(tsSec)) }
export function cmdSetSerial(code) {
  return packFrame(UC.SET_SERIAL, u32ToHex(Number(code)))
}
export function cmdSetProdDate(dateNum) {
  return packFrame(UC.SET_PROD_DATE, u32ToHex(Number(dateNum)))
}
export function cmdAuthBP(on)    { return packFrame(UC.AUTH_BP, on ? '01' : '00') }
export function cmdAuthSleep(on) { return packFrame(UC.AUTH_SLEEP, on ? '01' : '00') }
export function cmdGetSleep(tsSec) { return packFrame(UC.UP_SLEEP, u32ToHex(tsSec)) }
export function cmdGetSleepPack(packId) {
  return packFrame(UC.UP_SLEEP_PKG, packId.toString(16).padStart(2, '0'))
}

// ============ 拆包 ============
export function hexToBytes(hex) {
  return (hex.match(/[\da-f]{2}/gi) || []).map(h => parseInt(h, 16))
}
export function parseFrame(hex) {
  const b = hexToBytes(hex)
  if (b.length < 8 || b[0] !== 0xA6 || b[1] !== 0x6A) return null
  const len = (b[2] << 8) | b[3]
  if (b.length !== 4 + len) return null
  return { cmd: b[4], data: b.slice(5, 4 + len - 2), len }
}

// ============ 体征包 0x25 ============
export function decodeBodyInfo(d) {
  return {
    zczt: d[0], xtpl: d[1], hxpl: d[2], tdzt: d[3], nssj: d[4],
    wd: (d[5] === 0xAA && d[6] === 0xAA) ? null : ((d[5] << 8) | d[6]) / 100,
    ssy: d[7] === 0xFF ? null : d[7],
    szy: d[8] === 0xFF ? null : d[8]
  }
}

// ============ 波形包 0x2B ============
export function decodeDrawSignal(data) {
  const FIXED = 7
  const chBytes = data.length - FIXED
  const chNum = Math.max(0, Math.floor(chBytes / 2))

  const chs = []
  let p = 0
  for (let i = 0; i < chNum; i++) {
    let v = (data[p + 1] << 8) | data[p]
    if (v & 0x8000) v -= 0x10000
    chs.push(v)
    p += 2
  }
  const xtpl = data[p++]
  const hxpl = data[p++]
  const ssy  = data[p] === 0xFF ? null : data[p]
  const szy  = data[p + 1] === 0xFF ? null : data[p + 1]
  p += 2
  const xynd = data[p++]
  const wd = (data[p] === 0xAA && data[p + 1] === 0xAA)
    ? null
    : ((data[p] << 8) | data[p + 1]) / 100

  return { chs, xtpl, hxpl, ssy, szy, xynd, wd, chNum }
}

export function spo2Text(v) {
  if (v === 0x62) return 98
  if (v === 0x61) return 97
  if (v === 0x60) return 96
  return null
}

// ============ 设备信息 0x34 ============
export function decodeDevInfo(bytes) {
  let p = 0
  const out = {}

  const skipSemi = () => { if (bytes[p] === 0x3B) p++ }

  const readStr = () => {
    let s = ''
    while (p < bytes.length && bytes[p] !== 0 && bytes[p] !== 0x3B) {
      s += String.fromCharCode(bytes[p++])
    }
    if (bytes[p] === 0) p++
    skipSemi()
    return s
  }

  const readU16BE = () => {
    const v = (bytes[p] << 8) | bytes[p + 1]
    p += 2
    return v
  }

  const readU32BE = () => {
    const v = (bytes[p] << 24) | (bytes[p + 1] << 16) | (bytes[p + 2] << 8) | bytes[p + 3]
    p += 4
    return v >>> 0
  }

  const readMac = () => {
    let s = ''
    for (let i = 0; i < 18; i++) s += String.fromCharCode(bytes[p++])
    skipSemi()
    return s.replace(/\u0000/g, '')
  }

  const readVerDate = () => {
    const raw = (bytes[p] << 8) | bytes[p + 1]
    p += 2
    skipSemi()
    const y = raw & 0x3F
    const m = (raw >> 6) & 0x1F
    const d = (raw >> 11) & 0x1F
    return (2000 + y) + '-' + m + '-' + d
  }

  out.bootVersion = readVerDate()
  out.appVersion  = readVerDate()

  out.serialCode  = String(readU32BE()); skipSemi()
  out.productDate = readStr()
  out.printFlag   = bytes[p++]; skipSemi()

  out.ssid        = readStr()
  out.pwd         = readStr()
  out.serverIP    = readStr()
  out.serverPort  = readU16BE(); skipSemi()

  // 协议固定占位解析（4字节+2字节）
  readStr()
  readU16BE(); skipSemi()

  out.authBP      = bytes[p++]; skipSemi()
  out.authSleep   = bytes[p++]; skipSemi()

  // 协议固定占位解析（1字节）
  p++; skipSemi()

  out.tuyaDeviceID     = readStr()
  out.tuyaDeviceSecret = readStr()

  out.wifiMac = readMac()
  out.bleMac  = readMac()

  let uuid = ''
  for (let i = 0; i < 37; i++) uuid += String.fromCharCode(bytes[p++])
  out.writeUuid = uuid.replace(/\u0000/g, '')
  if (bytes[p] === 0) p++
  skipSemi()

  const remain = bytes.length - p
  const flag = bytes[p]

  if (remain === 0) {
    out.wifiIpMode = '该版本固件未支持'
    out.wifiIp = ''
    out.wifiNetmask = ''
    out.wifiGateway = ''
  } else if (flag === 0x02) {
    out.wifiIpMode = '未联网'
    out.wifiIp = 'null'
    out.wifiNetmask = 'null'
    out.wifiGateway = 'null'
    p++
  } else if (flag === 0x00 || flag === 0x01) {
    out.wifiIpMode = (flag === 0x00) ? '自动DHCP' : '静态Static'
    p++
    out.wifiIp      = readStr()
    out.wifiNetmask = readStr()
    let s = ''
    while (p < bytes.length && bytes[p] !== 0) s += String.fromCharCode(bytes[p++])
    out.wifiGateway = s || 'null'
  } else {
    out.wifiIpMode = '该版本固件未支持'
    out.wifiIp = ''
    out.wifiNetmask = ''
    out.wifiGateway = ''
  }

  return out
}

// ============ 0x28 WiFi 应答 ============
export function decodeWifiAck(d) {
  let p = 0
  let ssid = ''
  while (p < d.length && d[p] !== 0) ssid += String.fromCharCode(d[p++])
  if (d[p] === 0) p++
  if (d[p] === 0x3B) p++
  let pwd = ''
  while (p < d.length && d[p] !== 0) pwd += String.fromCharCode(d[p++])
  return { ssid, pwd }
}

// ============ 睡眠汇总 0x26 ============
export function decodeSleepSum(d) {
  if (d.length >= 25 && d[1] === 0xFF) {
    return { authorized: false }
  }
  const u16 = (i) => (d[i] << 8) | d[i + 1]
  const u32 = (i) => (((d[i] << 24) | (d[i + 1] << 16) | (d[i + 2] << 8) | (d[i + 3]) >>> 0))
  return {
    authorized: true,
    count: d[0],
    score: d[1],
    wakeNum: d[2],
    nightWakeMin: u16(3),
    sleepWakeMin: u16(5),
    sleepFallMin: u16(7),
    sleepLightMin: u16(9),
    sleepDeepMin: u16(11),
    sleepTotalMin: u16(13),
    moveSum: u16(15),
    startTime: u32(17),
    endTime: u32(21)
  }
}

// ============ 睡眠数据包 0x27 ============
export function decodeSleepData(d) {
  const packId = d[0]
  const num = d[1]
  const list = []
  let p = 2
  for (let i = 0; i < num; i++) {
    const time = ((d[p] << 24) | (d[p + 1] << 16) | (d[p + 2] << 8) | (d[p + 3]) >>> 0)
    list.push({
      time,
      scsmzt: d[p + 4],
      bcsmzt: d[p + 5],
      zlczt:  d[p + 6],
      dqxlz:  d[p + 7],
      dqhxz:  d[p + 8],
      tdcs:   d[p + 9]
    })
    p += 16
  }
  const score = (num > 0) ? d[p] : 0
  return { packId, num, list, score }
}

// ============ 时间 0x3C ============
export function decodeTimeAck(d) {
  return (((d[0] << 24) | (d[1] << 16) | (d[2] << 8) | d[3]) >>> 0)
}

// ============ 序列号 0x21 / 生产日期 0x22 ============
export function decodeSerialAck(d) {
  return String((((d[0] << 24) | (d[1] << 16) | (d[2] << 8) | d[3]) >>> 0))
}
export function decodeProdDateAck(d) {
  return (((d[0] << 24) | (d[1] << 16) | (d[2] << 8) | d[3]) >>> 0)
}

export function decodeAuthAck(d) { return d[0] }

// ============ 工具 ============
export function hex2ArrayBuffer(hex) {
  const arr = (hex.match(/[\da-f]{2}/gi) || []).map(h => parseInt(h, 16))
  return new Uint8Array(arr).buffer
}
export function ab2hex(buffer) {
  return Array.prototype.map.call(
    new Uint8Array(buffer),
    b => ('00' + b.toString(16)).slice(-2)
  ).join('')
}

// ============ 服务器 ============
function serverPayload(ip, port) {
  const ipHex = strToHex(ip)
  const p = (port >>> 0) & 0xFFFF
  const portHex = p.toString(16).padStart(4, '0')
  return ipHex + '00' + '3b' + portHex
}
export function cmdSetServerA(ip, port) { return packFrame(UC.SET_SERVER, serverPayload(ip, port)) }

// ============ 涂鸦 ============
export function cmdSetTuyaID(id)   { return packFrame(UC.SET_TUYA_ID,  strToHex(id)) }
export function cmdSetTuyaSecret(s){ return packFrame(UC.SET_TUYA_SEC, strToHex(s))  }

// ============ WiFi IP 模式 ============
export function cmdSetWifiDhcp() {
  return packFrame(UC.SET_WIFI_IP, '00')
}
export function cmdSetWifiStatic(ip, netmask, gateway) {
  const data = '01'
    + strToHex(ip)      + '00' + '3b'
    + strToHex(netmask) + '00' + '3b'
    + strToHex(gateway) + '00'
  return packFrame(UC.SET_WIFI_IP, data)
}

// ============ 报文模式切换 ============
export function cmdSetMessageMode() { return packFrame(UC.SET_MSG_MODE) }

// ============ 日志 ============
export function cmdGetLogPack(tsSec) { return packFrame(UC.UP_LOG, u32ToHex(tsSec)) }
export function cmdGetLogData(packId) {
  return packFrame(UC.UP_LOG_STATE, u32ToHex(packId))
}

// ============ 4G ICCID ============
export function cmdGetIccid() { return packFrame(UC.GET_4G_ICCID) }

// ============ 报文解析 ============
export function decodeServerAck(d) {
  let p = 0, ip = ''
  while (p < d.length && d[p] !== 0 && d[p] !== 0x3B) ip += String.fromCharCode(d[p++])
  if (d[p] === 0) p++
  if (d[p] === 0x3B) p++
  const port = d.length >= p + 2 ? ((d[p] << 8) | d[p + 1]) : 0
  return { ip, port }
}
export function decodeTuyaAck(d) {
  let s = ''
  for (const b of d) { if (b === 0) break; s += String.fromCharCode(b) }
  return s
}
export function decodeWifiIpAck(d) {
  const flag = d[0]
  if (flag === 0) return { mode: 'dhcp' }
  let p = 1
  const read = () => {
    let s = ''
    while (p < d.length && d[p] !== 0 && d[p] !== 0x3B) s += String.fromCharCode(d[p++])
    if (d[p] === 0) p++
    if (d[p] === 0x3B) p++
    return s
  }
  return { mode: 'static', ip: read(), netmask: read(), gateway: read() }
}
export function decodeLogAck(d) {
  return ((d[0] << 24) | (d[1] << 16) | (d[2] << 8) | d[3]) >>> 0
}

// ============ 日志数据包 0x30 ============
export function decodeLogData(d) {
  const packId = d[0]
  const num = d[1]
  const list = []
  let p = 2
  for (let i = 0; i < num; i++) {
    const ts = ((d[p] << 24) | (d[p + 1] << 16) | (d[p + 2] << 8) | d[p + 3]) >>> 0
    let text = ''
    for (let j = 4; j < 32; j++) {
      const b = d[p + j]
      if (b === 0) break
      text += String.fromCharCode(b)
    }
    list.push({ ts, text })
    p += 32
  }
  return { packId, num, list }
}

export function tsToString(ts) {
  if (!ts) return ''
  const d = new Date(ts * 1000)
  const y = d.getFullYear()
  const m = String(d.getMonth() + 1).padStart(2, '0')
  const day = String(d.getDate()).padStart(2, '0')
  const hh = String(d.getHours()).padStart(2, '0')
  const mi = String(d.getMinutes()).padStart(2, '0')
  const ss = String(d.getSeconds()).padStart(2, '0')
  return `${y}-${m}-${day} ${hh}:${mi}:${ss}`
}

export function decodeIccidAck(d) {
  if (d[0] !== 0x01) return ''
  let s = ''
  for (let i = 1; i < d.length && i <= 20; i++) s += String.fromCharCode(d[i])
  return s.replace(/\u0000/g, '')
}

// ============ 通用校验 ============
export function verifyEcho({ name, sent, echo }) {
  const a = String(sent)
  const b = String(echo)
  const ok = a === b
  console.log(`[echo] ${name} ${ok ? 'OK' : 'MISMATCH'}  sent="${a}"  echo="${b}"`)
  return ok
}

export function handleEchoResult({ name, sent, echo, that }) {
  const ok = verifyEcho({ name, sent, echo })
  if (ok) {
    that.setData({ log: name + ' 设置成功（回读一致）' })
    wx.showToast({ title: '设置成功', icon: 'success' })
  } else {
    that.setData({ log: name + ' 回读不一致！' })
    wx.showModal({
      title: name + ' 设置异常',
      content: `下发：${sent}\n回读：${echo}`,
      showCancel: false
    })
  }
  return ok
}
