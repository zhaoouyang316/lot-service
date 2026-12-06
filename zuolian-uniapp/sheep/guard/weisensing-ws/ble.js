// ============ 厂商 ws 工程 utils/ble.js 原样拷贝（2026-11-25）============
// 来源：C:\Users\Kaka\Documents\Obsidian Vault\raw\sources\需求文档\小享守护\维森感知\ws\utils\ble.js
// 未经任何修改（仅此注释）。wx.* 只在微信小程序端可用——本模块仅被
// pages/guard/device/ble-provision-ws.vue（厂商方案 A/B 页）使用。
export function isEmpty(s) { return s === null || s === undefined || s === '' }

export function toastError(msg) {
  wx.showToast({ title: msg, icon: 'none', duration: 1500 })
}

export function openAdapter() {
  return new Promise((resolve, reject) => {
    wx.openBluetoothAdapter({
      success: resolve,
      fail: () => reject(new Error('请打开蓝牙'))
    })
  })
}

export function startDiscovery() {
  return new Promise((resolve, reject) => {
    wx.startBluetoothDevicesDiscovery({
      allowDuplicatesKey: true,
      success: resolve,
      fail: reject
    })
  })
}

export function stopDiscovery() {
  try { wx.stopBluetoothDevicesDiscovery() } catch (e) {}
}

export function connect(deviceId) {
  return new Promise((resolve, reject) => {
    wx.createBLEConnection({ deviceId, success: resolve, fail: reject })
  })
}

export function getServices(deviceId) {
  return new Promise((resolve, reject) => {
    wx.getBLEDeviceServices({ deviceId, success: resolve, fail: reject })
  })
}

export function getCharacteristics(deviceId, serviceId) {
  return new Promise((resolve, reject) => {
    wx.getBLEDeviceCharacteristics({ deviceId, serviceId, success: resolve, fail: reject })
  })
}

export function enableNotify(deviceId, serviceId, charId) {
  return new Promise((resolve, reject) => {
    wx.notifyBLECharacteristicValueChange({
      deviceId, serviceId, characteristicId: charId, state: true,
      success: resolve,
      fail: reject
    })
  })
}

export function writeValue(deviceId, serviceId, charId, buffer) {
  return new Promise((resolve, reject) => {
    wx.writeBLECharacteristicValue({
      deviceId, serviceId, characteristicId: charId, value: buffer,
      success: resolve,
      fail: reject
    })
  })
}

export function close(deviceId) {
  try { wx.closeBLEConnection({ deviceId }) } catch (e) {}
}

export function scanFirst(nameFilter, timeout = 15000) {
  return new Promise((resolve, reject) => {
    let done = false
    const timer = setTimeout(() => {
      if (done) return
      done = true
      stopDiscovery()
      reject(new Error('搜索超时，未找到设备'))
    }, timeout)

    wx.onBluetoothDeviceFound((res) => {
      if (done) return
      for (const dev of res.devices) {
        const name = dev.name || dev.localName || ''
        if (!name) continue
        if (nameFilter(name, dev)) {
          done = true
          clearTimeout(timer)
          stopDiscovery()
          resolve(dev)
          return
        }
      }
    })

    startDiscovery().catch(err => {
      if (done) return
      done = true
      clearTimeout(timer)
      reject(err)
    })
  })
}

export async function connectAndSubscribe(deviceId) {
  await connect(deviceId)
  const sRes = await getServices(deviceId)
  const serviceId = sRes.services[0].uuid
  const cRes = await getCharacteristics(deviceId, serviceId)
  let writeChar = null, notifyChar = null
  for (const c of cRes.characteristics) {
    if (c.properties.write  && !writeChar)  writeChar  = c.uuid
    if (c.properties.notify && !notifyChar) notifyChar = c.uuid
  }
  if (!writeChar)  writeChar  = cRes.characteristics[0].uuid
  if (!notifyChar) notifyChar = writeChar
  await enableNotify(deviceId, serviceId, notifyChar)
  return { deviceId, serviceId, writeChar, notifyChar }
}
