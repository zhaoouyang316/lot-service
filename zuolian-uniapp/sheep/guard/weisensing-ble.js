// Weisensing BLE provisioning protocol (蓝牙设置WIFI 协议 V2.1, 2024-10-08 客户版).
// Frame on the BLE channel: A6 6A | LEN(2B BE, = 1+dataLen+2) | CMD | DATA | CRC(2B BE).
// CRC-16/USB over CMD+DATA only — ported 1:1 from the backend WeisensingCrc16Usb (reflected
// poly 0xA001, init 0xFFFF, xorout 0xFFFF; 真机 2026-11-13 定案). The TCP gateway frame
// (A88A|SC|TIME|…) is a DIFFERENT layout — this file is BLE-only, never mix them.
// Pure functions only (no uni.* API): frame IO lives in the page so this stays testable.

export const BLE_CMD = {
  GET_SETTINGS: 0x94,
  SETTINGS_ACK: 0x34,
  SET_WIFI: 0x88, // UC_SET_WIFI_SSID_PWD_CMD: DATA = SSID\0 ; PWD\0
  SET_SERVER: 0x89, // UC_SET_SERVER_IP_PORT_CMD: DATA = host\0 ; port(2B BE)
  WIFI_ACK: 0x28, // MAT_WIFI_SSID_PWD_ACK: DATA = SSID\0 ; PWD\0
  SERVER_ACK: 0x29, // MAT_SERVER_IP_PORT_ACK: DATA = host\0 ; port(2B BE)
};

const HEADER = [0xa6, 0x6a];
const SEPARATOR = 0x3b; // ';'
const MAX_FRAME = 2048; // sanity cap; real frames are tens of bytes

const BLE_BASE = '-0000-1000-8000-00805f9b34fb';

function shortUuid(uuid) {
  const value = String(uuid || '').toLowerCase().replace(BLE_BASE, '');
  return value.replace(/^0+/, '');
}

export function isWeisensingService(uuid) {
  return ['ff', 'ff00'].includes(shortUuid(uuid));
}

export function matchWeisensingAdvertisement(device, serialNo) {
  const names = [device.name, device.localName].map((value) => String(value || '').trim());
  const numbers = names.map((name) => name.match(/\d{10}/)?.[0]).filter(Boolean);
  const target = numbers.includes(String(serialNo || '').trim());
  const vendor = (device.advertisServiceUUIDs || []).some(isWeisensingService);
  return { target, vendor, matched: vendor || numbers.length > 0 };
}

export function selectWeisensingChannels(serviceId, characteristics) {
  const writable = characteristics.filter(({ properties = {} }) => properties.write || properties.writeWithoutResponse);
  const notifying = characteristics.filter(({ properties = {} }) => properties.notify || properties.indicate);
  const find = (list, id) => list.find(({ uuid }) => shortUuid(uuid) === id);
  const write = find(writable, 'ff01') || writable[0];
  const notify = find(notifying, 'ff01') || find(notifying, 'ff02') || notifying[0];
  if (!write || !notify) return null;
  const preferred = shortUuid(write.uuid) === 'ff01' && ['ff01', 'ff02'].includes(shortUuid(notify.uuid));
  return {
    preferred,
    write: { serviceId, characteristicId: write.uuid, writeType: write.properties.write ? 'write' : 'writeNoResponse' },
    notify: { serviceId, characteristicId: notify.uuid },
  };
}

// V2.1 §2.11 describes the serial field with contradictory byte-order wording.
// Compare the two interpretations to the SN on the device. Ignore the remaining settings.
export function settingsSerialCandidates(data) {
  if (data.length < 11 || data[2] !== SEPARATOR || data[5] !== SEPARATOR || data[10] !== SEPARATOR) {
    throw new Error('设备设置信息格式不正确');
  }
  const bytes = data.slice(6, 10);
  const read = (seq) => String(seq.reduce((value, byte) => value * 256 + byte, 0)).padStart(10, '0');
  return [...new Set([read(bytes), read(bytes.slice().reverse())])];
}

/** CRC-16/USB (reflected MODBUS + xorout 0xFFFF) — mirrors WeisensingCrc16Usb.compute. */
export function crc16Usb(bytes) {
  let crc = 0xffff;
  for (let i = 0; i < bytes.length; i++) {
    crc ^= bytes[i] & 0xff;
    for (let b = 0; b < 8; b++) {
      crc = crc & 1 ? (crc >>> 1) ^ 0xa001 : crc >>> 1;
    }
  }
  return (crc ^ 0xffff) & 0xffff;
}

/** Minimal UTF-8 encode (codePoint-aware, no TextEncoder dependency for MP runtimes). */
export function utf8Encode(text) {
  const out = [];
  const value = String(text == null ? '' : text);
  for (let i = 0; i < value.length; i++) {
    let code = value.codePointAt(i);
    if (code > 0xffff) i++; // surrogate pair consumed by codePointAt
    if (code < 0x80) out.push(code);
    else if (code < 0x800) out.push(0xc0 | (code >> 6), 0x80 | (code & 0x3f));
    else if (code < 0x10000) out.push(0xe0 | (code >> 12), 0x80 | ((code >> 6) & 0x3f), 0x80 | (code & 0x3f));
    else out.push(0xf0 | (code >> 18), 0x80 | ((code >> 12) & 0x3f), 0x80 | ((code >> 6) & 0x3f), 0x80 | (code & 0x3f));
  }
  return out;
}

/** Minimal UTF-8 decode (byte array -> string). */
export function utf8Decode(bytes) {
  const chars = [];
  for (let i = 0; i < bytes.length; ) {
    const b = bytes[i] & 0xff;
    let code;
    if (b < 0x80) { code = b; i += 1; }
    else if (b < 0xe0) { code = ((b & 0x1f) << 6) | (bytes[i + 1] & 0x3f); i += 2; }
    else if (b < 0xf0) { code = ((b & 0x0f) << 12) | ((bytes[i + 1] & 0x3f) << 6) | (bytes[i + 2] & 0x3f); i += 3; }
    else { code = ((b & 0x07) << 18) | ((bytes[i + 1] & 0x3f) << 12) | ((bytes[i + 2] & 0x3f) << 6) | (bytes[i + 3] & 0x3f); i += 4; }
    chars.push(String.fromCodePoint(code));
  }
  return chars.join('');
}

/** Build a full BLE frame (Uint8Array). data: plain byte array. */
export function buildFrame(cmd, data) {
  const payload = [cmd & 0xff, ...data.map((b) => b & 0xff)];
  const len = payload.length + 2; // CMD + DATA + CRC
  const crc = crc16Usb(payload);
  return new Uint8Array([...HEADER, (len >> 8) & 0xff, len & 0xff, ...payload, (crc >> 8) & 0xff, crc & 0xff]);
}

/**
 * Streaming frame reassembler: BLE notify delivers 20-byte fragments, frames may split or
 * share packets. feed(bytes) returns every complete CRC-valid frame as {cmd, data}.
 * Noise before a header is dropped; a bad LEN/CRC resynchronizes one byte later.
 */
export class WeisensingFrameAssembler {
  constructor() {
    this.buffer = [];
    this.dropped = 0;
  }

  feed(bytes) {
    for (const b of bytes) this.buffer.push(b & 0xff);
    const frames = [];
    for (;;) {
      const start = this.buffer.findIndex((b, i) => b === 0xa6 && this.buffer[i + 1] === 0x6a);
      if (start < 0) {
        const keep = this.buffer[this.buffer.length - 1] === HEADER[0] ? 1 : 0;
        this.dropped += this.buffer.length - keep;
        this.buffer.splice(0, this.buffer.length - keep);
        return frames;
      }
      if (start > 0) {
        this.dropped += start;
        this.buffer.splice(0, start);
      }
      if (this.buffer.length < 4) return frames; // LEN not readable yet
      const len = (this.buffer[2] << 8) | this.buffer[3];
      if (len < 3 || len > MAX_FRAME) { // LEN = CMD(1)+DATA+CRC(2): minimum 3, empty DATA is legal
        this.dropped += 1;
        this.buffer.splice(0, 1); // bad length: resync from the next byte
        continue;
      }
      const total = 4 + len;
      if (this.buffer.length < total) return frames; // frame incomplete
      const frame = this.buffer.splice(0, total);
      const dataLen = len - 3; // minus CMD(1) + CRC(2)
      const crcGot = (frame[4 + 1 + dataLen] << 8) | frame[4 + 2 + dataLen];
      if (crc16Usb(frame.slice(4, 4 + 1 + dataLen)) === crcGot) {
        frames.push({ cmd: frame[4], data: frame.slice(5, 5 + dataLen) });
      } else {
        this.dropped += total; // CRC mismatch: drop the whole frame
      }
    }
  }
}

/** DATA for 0x88: SSID\0 ; PWD\0 (协议限制：SSID/PWD ≤18 字节、不支持中文/空格). */
export function buildSetWifiData(ssid, password) {
  return [...utf8Encode(ssid), 0x00, SEPARATOR, ...utf8Encode(password), 0x00];
}

/** DATA for 0x89: host\0 ; port(2B BE). */
export function buildSetServerData(host, port) {
  if (!Number.isInteger(port) || port <= 0 || port > 0xffff) throw new Error('端口无效');
  return [...utf8Encode(host), 0x00, SEPARATOR, (port >> 8) & 0xff, port & 0xff];
}

/** Parse 0x28 DATA (SSID\0;PWD\0) -> {ssid, password}. Lenient: tail junk ignored. */
export function parseWifiAck(data) {
  const sep = data.indexOf(SEPARATOR);
  const ssidBytes = sep > 0 ? data.slice(0, Math.max(0, sep - 1)) : []; // strip trailing \0
  const pwdBytes = sep >= 0 && sep + 1 < data.length ? data.slice(sep + 1) : [];
  return { ssid: utf8Decode(stripNull(ssidBytes)), password: utf8Decode(stripNull(pwdBytes)) };
}

/** Parse 0x29 DATA (host\0;port 2B BE) -> {host, port}; null when malformed. */
export function parseServerAck(data) {
  const sep = data.indexOf(SEPARATOR);
  if (sep < 0 || data.length < sep + 3) return null;
  const hostBytes = sep > 0 ? data.slice(0, Math.max(0, sep - 1)) : [];
  const port = ((data[sep + 1] & 0xff) << 8) | (data[sep + 2] & 0xff);
  return { host: utf8Decode(stripNull(hostBytes)), port };
}

function stripNull(bytes) {
  const end = bytes.indexOf(0x00);
  return end >= 0 ? bytes.slice(0, end) : bytes;
}

/** Protocol limits (label rules from 蓝牙设置WIFI.md §3.5/3.6). */
export const WIFI_FIELD_LIMIT = { MAX_BYTES: 18, HINT: '不支持中文和空格，最多18个字符' };
export const SERVER_FIELD_LIMIT = { MAX_BYTES: 101 };

/** Field validation shared by the form and the sender. Returns error text or null. */
export function validateProvisionForm({ ssid, password, host, port }) {
  if (!ssid || !ssid.trim()) return '请输入 WiFi 名称';
  if (utf8Encode(ssid).length > WIFI_FIELD_LIMIT.MAX_BYTES) return `WiFi 名称${WIFI_FIELD_LIMIT.HINT}`;
  // 2026-11-25 对齐厂商 ws 工程 pages/config：密码必填
  if (!password) return '请输入 WiFi 密码';
  if (/[\u4e00-\u9fa5\s\x00;]/.test(ssid)) return `WiFi 名称${WIFI_FIELD_LIMIT.HINT}，不能包含分号`;
  if (password && (utf8Encode(password).length > WIFI_FIELD_LIMIT.MAX_BYTES || /[\u4e00-\u9fa5\s\x00;]/.test(password))) {
    return `WiFi 密码${WIFI_FIELD_LIMIT.HINT}`;
  }
  if (!host || !host.trim()) return '请输入服务器地址';
  if (utf8Encode(host).length > SERVER_FIELD_LIMIT.MAX_BYTES) return '服务器地址过长';
  const portNumber = Number(port);
  if (!Number.isInteger(portNumber) || portNumber <= 0 || portNumber > 0xffff) return '端口无效';
  return null;
}
