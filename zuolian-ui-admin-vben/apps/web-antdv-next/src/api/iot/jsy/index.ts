import type { PageParam, PageResult } from '@vben/request';

import { requestClient } from '#/api/request';

/**
 * 及时优（JSY）测量记录查询（设备详情页「测量记录」tab）。
 *
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone。
 * 数据源：MySQL iot_jsy_training_record / iot_jsy_bphr_record（2026-11-26 定案：不入 TD）；
 * 隐私：不含 mobile/userName（Q7）；镜像 weisensing/yunfan API 范式。
 * 设计依据：及时优/后台管理-设备详情页设计.md。
 */
export namespace IotJsyApi {
  /** 训练记录（iot_jsy_training_record） */
  export interface TrainingRecord {
    id?: number;
    deviceId?: number;
    deviceSn?: string;
    recordId?: string;
    eventId?: string;
    /** 1=WiFi 直连 2=蓝牙代理 */
    uploadMethod?: number;
    pressure?: number;
    /** 训练时长（分钟） */
    trainDuration?: number;
    mode?: string;
    program?: string;
    /** OK/STOP/EE1/EE2 */
    trainState?: string;
    startTime?: string;
    endTime?: string;
    occurredTime?: string;
    receiveTime?: Date;
  }

  /** 血压心率记录（iot_jsy_bphr_record） */
  export interface BpHrRecord {
    id?: number;
    deviceId?: number;
    deviceSn?: string;
    recordId?: string;
    eventId?: string;
    uploadMethod?: number;
    sbpLeft?: number;
    dbpLeft?: number;
    sbpRight?: number;
    dbpRight?: number;
    heartRate?: number;
    measureTime?: string;
    occurredTime?: string;
    receiveTime?: Date;
  }

  /** 最新测量（概览卡） */
  export interface Latest {
    training?: TrainingRecord;
    bphr?: BpHrRecord;
  }

  /** 按设备分页查询 */
  export interface RecordPageReq extends PageParam {
    deviceId: number;
  }
}

/** 概览卡：最近一次训练 + 最近一次血压心率 */
export function getJsyLatest(deviceId: number) {
  return requestClient.get<IotJsyApi.Latest>('/iot/jsy/record/latest', {
    params: { deviceId },
  });
}

/** 训练记录分页（id 倒序 = 接收时间倒序） */
export function getJsyTrainingPage(params: IotJsyApi.RecordPageReq) {
  return requestClient.get<PageResult<IotJsyApi.TrainingRecord>>(
    '/iot/jsy/record/training/page',
    { params },
  );
}

/** 血压心率记录分页（id 倒序 = 接收时间倒序） */
export function getJsyBpHrPage(params: IotJsyApi.RecordPageReq) {
  return requestClient.get<PageResult<IotJsyApi.BpHrRecord>>(
    '/iot/jsy/record/bp-hr/page',
    { params },
  );
}
