import type { PageParam, PageResult } from '@vben/request';

import { requestClient } from '#/api/request';

export namespace IotWeisensingApi {
  /** 维森设备（iot_device 联 device_info 上报留存 + TCP 在线状态） */
  export interface Device {
    id?: number;
    scCode?: string;
    deviceName?: string;
    nickname?: string;
    serialNumber?: string;
    productId?: number;
    productKey?: string;
    /** 设备状态：0 未激活 / 1 在线 / 2 离线 */
    state?: number;
    /** TCP 会话在线（当前进程注册表实时值） */
    online?: boolean;
    appVersion?: number;
    appVersionText?: string;
    bootVersion?: number;
    /** 0 WiFi / 1 4G */
    networkType?: number;
    wifiSsid?: string;
    /** 心跳回显服务器地址（与目标不一致需关注） */
    serverAddress?: string;
    serverPort?: number;
    lastHeartbeatTime?: Date;
    createTime?: Date;
  }

  /** 维森设备新增（SC + 产品） */
  export interface DeviceCreateReq {
    /** SC 编号（1~10 位数字） */
    sc: string;
    deviceName: string;
    productId: number;
    nickname?: string;
  }

  /** 维森设备分页查询 */
  export interface DevicePageReq extends PageParam {
    deviceName?: string;
    scCode?: string;
  }

  /** 维森告警记录 */
  export interface AlarmRecord {
    id?: number;
    deviceId?: number;
    /** SOS / CALL / BED_ABNORMAL / LIQUID / OFF_BED / ON_BED */
    alarmType?: string;
    /** 1 普通 / 2 紧急 */
    alarmLevel?: number;
    detail?: string;
    deviceTime?: Date;
    /** 0 未处理 / 1 已处理 */
    handleStatus?: number;
    handler?: string;
    handleTime?: Date;
    handleRemark?: string;
    createTime?: Date;
  }

  /** 维森告警分页查询 */
  export interface AlarmPageReq extends PageParam {
    deviceId?: number;
    alarmType?: string;
    handleStatus?: number;
    createTime?: [Date, Date];
  }

  /** 维森命令日志 */
  export interface CommandLog {
    id?: number;
    deviceId?: number;
    /** 命令码十进制（106=0x6A 等） */
    command?: number;
    commandName?: string;
    payloadHex?: string;
    /** PENDING / SENT / ACKED / TIMEOUT / FAILED */
    status?: string;
    error?: string;
    ackPayloadHex?: string;
    ackTime?: Date;
    retryCount?: number;
    createTime?: Date;
  }

  /** 维森命令日志分页查询 */
  export interface CommandPageReq extends PageParam {
    deviceId?: number;
    command?: number;
    status?: string;
    createTime?: [Date, Date];
  }

  /** 0x6A 改配服务器 */
  export interface ConfigServerReq {
    deviceId: number;
    host: string;
    port: number;
  }

  /** 0x6B 配 WiFi（设备重连新热点） */
  export interface ConfigWifiReq {
    deviceId: number;
    ssid: string;
    password: string;
  }

  /** 0x7C WiFi IP 模式（0 DHCP / 1 静态） */
  export interface ConfigWifiIpReq {
    deviceId: number;
    mode: number;
  }

  /** 设备编辑（SC/产品/名称为身份字段不可改，只改备注/序列号） */
  export interface DeviceUpdateReq {
    id: number;
    nickname?: string;
    serialNumber?: string;
  }

  /** 维森固件（上传自动算 sha256/PackNum/版本展示） */
  export interface Firmware {
    id?: number;
    /** 协议版本原始值（VERIFIED 比对用） */
    versionRaw?: number;
    versionText?: string;
    filePath?: string;
    fileSize?: number;
    sha256?: string;
    /** 每包字节数（厂商实测 2019） */
    packSize?: number;
    packNum?: number;
    /** ENABLED / DISABLED（停用后不可发起新升级） */
    status?: string;
    remark?: string;
    createTime?: Date;
  }

  /** 固件分页查询 */
  export interface FirmwarePageReq extends PageParam {
    versionText?: string;
    status?: string;
  }

  /** 固件更新（备注/启停；升级参数登记后不可变） */
  export interface FirmwareUpdateReq {
    id: number;
    status?: string;
    remark?: string;
  }

  /** OTA 升级会话（进度 currentPack/totalPack） */
  export interface OtaSession {
    id?: number;
    deviceId?: number;
    firmwareId?: number;
    /** MANUAL 后台 / DEVICE 设备 0x0B */
    triggerMode?: string;
    /** PENDING / ANNOUNCED / TRANSFERRING / COMPLETE / VERIFIED / CANCELLED / FAILED */
    status?: string;
    /** 当前包（-1 尚未应答） */
    currentPack?: number;
    totalPack?: number;
    retryCount?: number;
    startTime?: Date;
    finishTime?: Date;
    error?: string;
    createTime?: Date;
  }

  /** OTA 会话分页查询 */
  export interface OtaPageReq extends PageParam {
    deviceId?: number;
    firmwareId?: number;
    status?: string;
  }

  /** OTA 批量发起 */
  export interface OtaStartReq {
    deviceIds: number[];
    firmwareId: number;
  }

  /** OTA 单台发起结果（逐台独立成败） */
  export interface OtaStartResult {
    deviceId?: number;
    sessionId?: number;
    success?: boolean;
    errorMessage?: string;
  }
}

// ---------- 设备 ----------

/** 获得维森设备分页（联 device_info + TCP 在线） */
export function getWeisensingDevicePage(
  params: IotWeisensingApi.DevicePageReq,
) {
  return requestClient.get<PageResult<IotWeisensingApi.Device>>(
    '/iot/weisensing-device/page',
    { params },
  );
}

/** 获得维森设备详情 */
export function getWeisensingDevice(id: number) {
  return requestClient.get<IotWeisensingApi.Device>(
    `/iot/weisensing-device/get?id=${id}`,
  );
}

/** 获得当前 TCP 在线维森设备列表 */
export function getWeisensingOnlineDevices() {
  return requestClient.get<IotWeisensingApi.Device[]>(
    '/iot/weisensing-device/online',
  );
}

/** 录入维森设备（SC + 产品；SC 唯一冲突友好提示） */
export function createWeisensingDevice(data: IotWeisensingApi.DeviceCreateReq) {
  return requestClient.post<number>('/iot/weisensing-device/create', data);
}

/** 删除维森设备 */
export function deleteWeisensingDevice(id: number) {
  return requestClient.delete(`/iot/weisensing-device/delete?id=${id}`);
}

/** 更新维森设备（备注昵称/序列号；身份字段不可改） */
export function updateWeisensingDevice(data: IotWeisensingApi.DeviceUpdateReq) {
  return requestClient.put<boolean>('/iot/weisensing-device/update', data);
}

/** 改配 WiFi（0x6B，OTA 互斥；设备重连新热点） */
export function configWeisensingWifi(data: IotWeisensingApi.ConfigWifiReq) {
  return requestClient.post<number>(
    '/iot/weisensing-command/config-wifi',
    data,
  );
}

/** 设置 WiFi IP 模式（0x7C，OTA 互斥；0 DHCP / 1 静态） */
export function configWeisensingWifiIp(data: IotWeisensingApi.ConfigWifiIpReq) {
  return requestClient.post<number>(
    '/iot/weisensing-command/config-wifi-ip',
    data,
  );
}

// ---------- 固件 ----------

/** 上传固件 bin（multipart：file + versionRaw + packSize? + remark?） */
export function uploadWeisensingFirmware(data: FormData) {
  return requestClient.post<number>('/iot/weisensing-firmware/upload', data, {
    headers: { 'Content-Type': 'multipart/form-data' },
  });
}

/** 获得固件分页 */
export function getWeisensingFirmwarePage(
  params: IotWeisensingApi.FirmwarePageReq,
) {
  return requestClient.get<PageResult<IotWeisensingApi.Firmware>>(
    '/iot/weisensing-firmware/page',
    { params },
  );
}

/** 更新固件（备注/启停；升级参数登记后不可变） */
export function updateWeisensingFirmware(
  data: IotWeisensingApi.FirmwareUpdateReq,
) {
  return requestClient.put<boolean>('/iot/weisensing-firmware/update', data);
}

/** 删除固件（逻辑删；被会话引用时拦截） */
export function deleteWeisensingFirmware(id: number) {
  return requestClient.delete(`/iot/weisensing-firmware/delete?id=${id}`);
}

// ---------- OTA 升级 ----------

/** 批量发起升级（逐台独立成败，结果逐台返回） */
export function startWeisensingOta(data: IotWeisensingApi.OtaStartReq) {
  return requestClient.post<IotWeisensingApi.OtaStartResult[]>(
    '/iot/weisensing-ota/start',
    data,
  );
}

/** 获得升级会话分页（进度 currentPack/totalPack） */
export function getWeisensingOtaSessionPage(
  params: IotWeisensingApi.OtaPageReq,
) {
  return requestClient.get<PageResult<IotWeisensingApi.OtaSession>>(
    '/iot/weisensing-ota/page',
    { params },
  );
}

/** 取消升级（终态会话拦截；进行中置 CANCELLED） */
export function cancelWeisensingOta(id: number) {
  return requestClient.post<boolean>(`/iot/weisensing-ota/cancel?id=${id}`);
}

// ---------- 告警 ----------

/** 获得维森告警记录分页 */
export function getWeisensingAlarmPage(params: IotWeisensingApi.AlarmPageReq) {
  return requestClient.get<PageResult<IotWeisensingApi.AlarmRecord>>(
    '/iot/weisensing-alarm/page',
    { params },
  );
}

/** 处理维森告警（处理人/时间/备注闭环） */
export function handleWeisensingAlarm(id: number, handleRemark?: string) {
  return requestClient.put('/iot/weisensing-alarm/handle', {
    id,
    handleRemark,
  });
}

// ---------- 命令 ----------

/** 远程重启设备（0x75，OTA 互斥） */
export function rebootWeisensingDevice(deviceId: number) {
  return requestClient.post<number>('/iot/weisensing-command/reboot', {
    deviceId,
  });
}

/** 时间同步（0x64） */
export function syncWeisensingTime(deviceId: number) {
  return requestClient.post<number>('/iot/weisensing-command/sync-time', {
    deviceId,
  });
}

/** 查询设备信息（0x61，应答 0x01） */
export function queryWeisensingDeviceInfo(deviceId: number) {
  return requestClient.post<number>('/iot/weisensing-command/get-info', {
    deviceId,
  });
}

/** 查询设备状态（0x62，应答 0x02） */
export function queryWeisensingDeviceState(deviceId: number) {
  return requestClient.post<number>('/iot/weisensing-command/get-state', {
    deviceId,
  });
}

/** 查询在离床（0x6C） */
export function queryWeisensingBedState(deviceId: number) {
  return requestClient.post<number>('/iot/weisensing-command/get-onbed', {
    deviceId,
  });
}

/** 改配服务器指向（0x6A，OTA 互斥；断连视为成功） */
export function configWeisensingServer(data: IotWeisensingApi.ConfigServerReq) {
  return requestClient.post<number>(
    '/iot/weisensing-command/config-server',
    data,
  );
}

/** 获得维森命令日志分页（轮询命令结果） */
export function getWeisensingCommandPage(
  params: IotWeisensingApi.CommandPageReq,
) {
  return requestClient.get<PageResult<IotWeisensingApi.CommandLog>>(
    '/iot/weisensing-command/page',
    { params },
  );
}

/** 获得维森命令日志（轮询单条命令结果） */
export function getWeisensingCommand(id: number) {
  return requestClient.get<IotWeisensingApi.CommandLog>(
    `/iot/weisensing-command/get?id=${id}`,
  );
}
