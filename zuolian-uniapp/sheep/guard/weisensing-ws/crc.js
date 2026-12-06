// ============ 厂商 ws 工程 utils/crc.js 原样拷贝（2026-11-25）============
// 来源：C:\Users\Kaka\Documents\Obsidian Vault\raw\sources\需求文档\小享守护\维森感知\ws\utils\crc.js
// 未经任何修改，作为厂商方案 A/B 对照的权威实现。
export function crc16usb(hex) {
  if (!hex) return '0000'
  const bytes = []
  for (let i = 0; i < hex.length; i += 2) {
    bytes.push(parseInt(hex.substr(i, 2), 16))
  }
  let crc = 0xFFFF
  const poly = 0xA001
  for (let i = 0; i < bytes.length; i++) {
    crc ^= (bytes[i] & 0xFF)
    for (let j = 0; j < 8; j++) {
      if (crc & 1) { crc = (crc >> 1) ^ poly } else { crc >>= 1 }
    }
  }
  crc ^= 0xFFFF
  return crc.toString(16).padStart(4, '0').toLowerCase()
}
