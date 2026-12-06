import type { PageParam, PageResult } from '@vben/request';

import { requestClient } from '#/api/request';

/**
 * 守护跌倒/心跳/呼救告警（guard_fall_alert，2026-11-24 三源泛化）。
 *
 * [IOT-DEPLOY] owner=guard-server; modes=integrated,standalone。
 * admin 接口 /admin-api/guard/fall-alert/*；App 会员侧接口由小程序 sheep/api/guard/alert.js 调用。
 * 告警由 IoT 采集器跳变检测（跌倒/呼救 0→1、心跳 1→0）→ 实时总线 → guard 消费落库（按接收人一行）。
 */
export namespace GuardAlertApi {
  /** 告警行（admin 视图，含 eventId/推送诊断；receivedAt/handleTime 为 epoch 毫秒） */
  export interface Alert {
    id?: string;
    deviceId?: string;
    subjectId?: string;
    memberId?: number;
    imei?: string;
    /** FALL(跌倒)/HEARTBEAT(心跳异常)/HELP(语音呼救) */
    alertType?: string;
    fallStatus?: number;
    /** 告警快照（触发帧属性 + alertType） */
    alarm?: Record<string, any>;
    receivedAt?: number;
    /** WAITING/PUSHING/PUSHED/FAILED/SKIPPED（二期微信订阅消息推送） */
    notifyStatus?: string;
    readStatus?: number;
    /** UNHANDLED/CONFIRMED/FALSE_ALARM */
    handleStatus?: string;
    handlerType?: null | string;
    handlerId?: null | string;
    handleTime?: null | number;
    handleRemark?: null | string;
    eventId?: string;
    attemptCount?: number;
    lastError?: null | string;
    createTime?: number;
  }

  /** 告警分页查询 */
  export interface AlertPageReq extends PageParam {
    deviceId?: number;
    memberId?: number;
    alertType?: string;
    handleStatus?: string;
  }

  /** 告警处理（已确认/误报；处理人由后端从登录 admin 取，不信任客户端） */
  export interface AlertHandleReq {
    handleStatus: 'CONFIRMED' | 'FALSE_ALARM';
    remark?: string;
  }
}

/** 获得告警分页（租户级全量；类型/处理状态/设备/接收人筛选） */
export function getGuardAlertPage(params: GuardAlertApi.AlertPageReq) {
  return requestClient.get<PageResult<GuardAlertApi.Alert>>(
    '/guard/fall-alert/page',
    { params },
  );
}

/** 获得单条告警详情 */
export function getGuardAlert(id: string) {
  return requestClient.get<GuardAlertApi.Alert>(
    `/guard/fall-alert/get?id=${id}`,
  );
}

/** 处理告警（已确认/误报；重复处理覆盖更新） */
export function handleGuardAlert(
  id: string,
  data: GuardAlertApi.AlertHandleReq,
) {
  return requestClient.post<GuardAlertApi.Alert>(
    `/guard/fall-alert/handle?id=${id}`,
    data,
  );
}
