import { utf8Encode } from './weisensing-ble';

export function encodeYunfanWifi(ssid, password) {
  const name = utf8Encode(ssid);
  const key = utf8Encode(password);
  if (!name.length || name.length > 32) throw new Error('WiFi 名称须为 1 到 32 字节');
  if (key.length > 64) throw new Error('WiFi 密码不能超过 64 字节');
  return { name, key };
}

function frame(command, payload) {
  const bytes = Uint8Array.of(0x55, 0xaa, command, payload.length, ...payload, 0);
  bytes[bytes.length - 1] = bytes.reduce((sum, byte) => sum + byte, 0) & 0xff;
  return bytes.buffer;
}

function readReply(buffer) {
  const bytes = new Uint8Array(buffer);
  if (bytes.length < 5 || bytes[0] !== 0xaa || bytes[1] !== 0x55 || bytes.length !== bytes[3] + 5) return null;
  const bodySum = bytes.subarray(0, -1).reduce((sum, byte) => sum + byte, 0);
  return (bodySum & 0xff) === bytes[bytes.length - 1] ? bytes[2] : null;
}

export function createYunfanProvisioning(write, onStep) {
  const replies = [];
  let wake;
  let cancelled;
  let cancelWait;
  let sendingPassword = false;
  let wifiConnected = false;

  async function waitForReply(expected, isActive) {
    while (isActive()) {
      if (cancelled) throw cancelled;
      const index = replies.findIndex((reply) => reply === expected || reply === 0x01 || reply === 0x09 || reply === 0xa0);
      if (index >= 0) {
        const [reply] = replies.splice(index, 1);
        if (reply === expected) return;
        if (reply === 0x01) throw Object.assign(new Error('雷达报告配网帧校验失败'), { retryHandshake: true });
        if (reply === 0x09) throw new Error('雷达连接 WiFi 超时，请检查 2.4 GHz 网络');
        throw new Error('雷达未能连接 WiFi，请检查网络名称和密码');
      }
      await new Promise((resolve) => { wake = resolve; });
    }
  }

  async function exchange(expected, timeout, send) {
    let timer;
    let active = true;
    try {
      if (cancelled) throw cancelled;
      const reply = waitForReply(expected, () => active);
      await Promise.race([
        send ? Promise.all([reply, Promise.resolve().then(send)]) : reply,
        new Promise((_, reject) => {
          cancelWait = reject;
          timer = setTimeout(() => reject(Object.assign(new Error('未收到雷达确认，请检查配网指示灯和蓝牙距离'), {
            retryHandshake: true,
          })), timeout);
        }),
      ]);
    } finally {
      active = false;
      clearTimeout(timer);
      cancelWait = null;
      // 唤醒已结束的等待，避免超时后的等待器接收下一次握手的回包。
      if (wake) {
        const resolve = wake;
        wake = null;
        resolve();
      }
    }
  }

  return {
    receive(value) {
      const command = readReply(value);
      if (command === null || cancelled) return;
      if (sendingPassword && command === 0x08) wifiConnected = true;
      replies.push(command);
      if (wake) {
        const resolve = wake;
        wake = null;
        resolve();
      }
    },
    cancel(message) {
      cancelled = new Error(message);
      if (cancelWait) cancelWait(cancelled);
    },
    disconnected() {
      if (!wifiConnected) this.cancel('蓝牙已断开，雷达尚未确认联网');
    },
    async run({ name, key }) {
      for (let attempt = 1; attempt <= 4; attempt += 1) {
        if (cancelled) throw cancelled;
        replies.length = 0;
        onStep(attempt === 1 ? '正在发起配网…' : '正在重试配网握手…');
        try {
          await exchange(0x05, 8000, () => write(frame(0x01, [])));
          break;
        } catch (error) {
          if (!error.retryHandshake || attempt === 4) throw error;
          await new Promise((resolve) => setTimeout(resolve, 300));
        }
      }
      onStep('正在发送 WiFi 名称…');
      await exchange(0x06, 8000, () => write(frame(0x02, name)));
      onStep('正在发送 WiFi 密码…');
      sendingPassword = true;
      await exchange(0x07, 8000, () => write(frame(0x03, key)));
      onStep('等待雷达连接 WiFi…');
      await exchange(0x08, 45000);
    },
  };
}
