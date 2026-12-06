import type { PageParam, PageResult } from '@vben/request';

import { requestClient } from '#/api/request';

/**
 * 云帆瑞达 FDV6-W 人体跌倒探测器（方案②：deviceType=0 直连 + 分类「云帆」+ protocolType=yunfan）。
 *
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone。
 * 镜像维森 weisensing API 范式；设备主档复用 iot_device（IMEI=external_device_id），
 * 在线态派生自 device.state（Redis presence + 15min 超时），命令为 MQTT 下行 get/set，
 * 下发返回命令日志主键供轮询终态（PENDING→SENT→SUCCESS/FAIL/TIMEOUT）。
 */
export namespace IotYunfanApi {
  /** 云帆设备（iot_device，在线态派生自 device.state） */
  export interface Device {
    id?: number;
    imei?: string;
    deviceName?: string;
    nickname?: string;
    productId?: number;
    productKey?: string;
    /** 设备状态：0 未激活 / 1 在线 / 2 离线 */
    state?: number;
    /** 是否在线（派生自 device.state==ONLINE） */
    online?: boolean;
    serialNumber?: string;
    onlineTime?: Date;
    offlineTime?: Date;
    createTime?: Date;
  }

  /** 云帆设备新增（IMEI + 产品；deviceName 缺省取 IMEI） */
  export interface DeviceCreateReq {
    /** 设备 IMEI（external_device_id 身份） */
    imei: string;
    deviceName?: string;
    productId: number;
    nickname?: string;
  }

  /** 设备编辑（IMEI/产品/名称为身份字段不可改，只改备注/序列号） */
  export interface DeviceUpdateReq {
    id: number;
    nickname?: string;
    serialNumber?: string;
  }

  /** 云帆设备分页查询（分类「云帆」产品过滤） */
  export interface DevicePageReq extends PageParam {
    deviceName?: string;
    imei?: string;
  }

  /** 云帆远程命令日志（get/set 下行审计） */
  export interface CommandLog {
    id?: number;
    deviceId?: number;
    imei?: string;
    /** get/set */
    commandType?: string;
    /** 请求属性键 JSON 数组 */
    requestKeys?: string;
    /** 下行厂商报文 */
    payload?: string;
    /** PENDING/SENT/SUCCESS/FAIL/TIMEOUT */
    status?: string;
    /** 响应原文（params JSON 字符串，值均为字符串） */
    response?: string;
    errorMsg?: string;
    sentAt?: Date;
    respondedAt?: Date;
    timeoutAt?: Date;
    createTime?: Date;
  }

  /** 云帆命令日志分页查询 */
  export interface CommandPageReq extends PageParam {
    deviceId?: number;
    commandType?: string;
    status?: string;
    createTime?: [Date, Date];
  }

  /** 设置设备属性（下行 set；params 键须为模板 rw 属性，值须在值域内） */
  export interface CommandSetReq {
    deviceId: number;
    params: Record<string, any>;
  }

  /** 读取设备属性（下行 get；keys 须为模板可读属性） */
  export interface CommandGetReq {
    deviceId: number;
    keys: string[];
  }

  /** 物模型模板同步结果（产品级，单模板 FALL_DETECTOR_FDV6W，只补齐缺失属性） */
  export interface SyncModelResult {
    templateKey?: string;
    templateName?: string;
    createdCount?: number;
    totalCount?: number;
  }

  /** 云帆动作事件日志（FALL/HELP/RESIDENT 告警类跳变审计，iot_yunfan_event_log） */
  export interface EventLog {
    id?: number;
    deviceId?: number;
    imei?: string;
    /** 事件 UUID */
    eventId?: string;
    /** FALL(跌倒)/HELP(呼救)/RESIDENT(静止驻留) */
    eventType?: string;
    /** 触发属性名：fallStatus/askForHelp/residentStatus */
    eventKey?: string;
    eventValue?: string;
    /** 跳变前值（空=首次上报无前值） */
    prevValue?: string;
    /** 触发报文 params 原文（JSON） */
    params?: string;
    receivedAt?: Date;
    createTime?: Date;
  }

  /** 云帆动作事件日志分页查询 */
  export interface EventLogPageReq extends PageParam {
    deviceId?: number;
    eventType?: string;
    createTime?: [Date, Date];
  }
}

// ---------- 设备 ----------

/** 获得云帆设备分页（分类「云帆」产品过滤 + 在线态派生自 device.state） */
export function getYunfanDevicePage(params: IotYunfanApi.DevicePageReq) {
  return requestClient.get<PageResult<IotYunfanApi.Device>>(
    '/iot/yunfan-device/page',
    { params },
  );
}

/** 获得云帆设备详情 */
export function getYunfanDevice(id: number) {
  return requestClient.get<IotYunfanApi.Device>(
    `/iot/yunfan-device/get?id=${id}`,
  );
}

/** 录入云帆设备（IMEI + 产品；IMEI 唯一冲突友好提示） */
export function createYunfanDevice(data: IotYunfanApi.DeviceCreateReq) {
  return requestClient.post<number>('/iot/yunfan-device/create', data);
}

/** 更新云帆设备（备注昵称/序列号；身份字段不可改） */
export function updateYunfanDevice(data: IotYunfanApi.DeviceUpdateReq) {
  return requestClient.put<boolean>('/iot/yunfan-device/update', data);
}

/** 删除云帆设备 */
export function deleteYunfanDevice(id: number) {
  return requestClient.delete(`/iot/yunfan-device/delete?id=${id}`);
}

/** 同步云帆物模型模板到产品（deviceType=0 专属，只补齐缺失属性，不删时序数据） */
export function syncYunfanModel(productId: number) {
  return requestClient.post<IotYunfanApi.SyncModelResult>(
    `/iot/yunfan-device/sync-model?productId=${productId}`,
  );
}

// ---------- 命令 ----------

/** 设置设备属性（下行 set，返回命令主键供轮询） */
export function setYunfanProperties(data: IotYunfanApi.CommandSetReq) {
  return requestClient.post<number>('/iot/yunfan-command/set-properties', data);
}

/** 读取设备属性（下行 get，返回命令主键供轮询） */
export function getYunfanProperties(data: IotYunfanApi.CommandGetReq) {
  return requestClient.post<number>('/iot/yunfan-command/get-properties', data);
}

/** 获得命令日志（轮询单条命令结果） */
export function getYunfanCommand(id: number) {
  return requestClient.get<IotYunfanApi.CommandLog>(
    `/iot/yunfan-command/get?id=${id}`,
  );
}

/** 获得命令日志分页（设备维护页命令日志区块） */
export function getYunfanCommandPage(params: IotYunfanApi.CommandPageReq) {
  return requestClient.get<PageResult<IotYunfanApi.CommandLog>>(
    '/iot/yunfan-command/page',
    { params },
  );
}

// ---------- 事件日志 ----------

/** 获得动作事件日志分页（设备维护页「事件日志」页签：FALL/HELP/RESIDENT 跳变） */
export function getYunfanEventLogPage(params: IotYunfanApi.EventLogPageReq) {
  return requestClient.get<PageResult<IotYunfanApi.EventLog>>(
    '/iot/yunfan-event-log/page',
    { params },
  );
}
