import { requestClient } from '#/api/request';

export namespace GuardVoipApi {
  /** 微信设备注册行（guard_voip_device，Map 直出蛇形列） */
  export interface VoipDevice {
    id: number;
    tenant_id: number;
    hub_device_id: number;
    device_name: string;
    sn: string;
    model_id: string;
    register_status: number; // 0待注册 1已注册 2注册失败
    register_time: null | string;
    last_error: null | string;
    create_time: string;
    update_time: string;
  }

  /** 授权关系行（guard_voip_auth） */
  export interface VoipAuth {
    id: number;
    tenant_id: number;
    member_id: number;
    hub_device_id: number;
    auth_status: number; // 0未授权 1已授权
    auth_time: null | string;
    cancel_time: null | string;
    update_time: string;
  }

  /** 通话记录行（guard_voip_call，view 转驼峰 + epoch millis） */
  export interface VoipCall {
    callId: string;
    memberId: number;
    hubDeviceId: number;
    direction: number; // 1家属呼设备 2设备呼家属
    mediaType: number; // 1语音
    status: number; // 10呼叫中 20已接通 30已结束 40未接听 50已拒绝 60已取消
    endReason: null | number; // 1挂断 2拒接 3取消 4超时未接 5忙 9异常
    startTime: number;
    connectTime: null | number;
    endTime: null | number;
    memberReportTime: null | number;
    deviceReportTime: null | number;
  }

  export interface Page<T> {
    list: T[];
    total: number;
  }
}

/** 设备注册分页（状态 0/1/2、设备名模糊可选） */
export function getVoipDevicePage(params: {
  nameLike?: string;
  pageNo: number;
  pageSize: number;
  status?: number;
}) {
  return requestClient.get<GuardVoipApi.Page<GuardVoipApi.VoipDevice>>(
    '/guard/voip/device/page',
    { params },
  );
}

/** 重试 wecooper addDevice（入参为 XXSH 设备编号） */
export function reRegisterVoipDevice(data: { deviceName: string }) {
  return requestClient.post<boolean>('/guard/voip/device/re-register', data);
}

/** 授权关系分页（状态 0/1、设备过滤可选） */
export function getVoipAuthPage(params: {
  hubDeviceId?: number;
  pageNo: number;
  pageSize: number;
  status?: number;
}) {
  return requestClient.get<GuardVoipApi.Page<GuardVoipApi.VoipAuth>>(
    '/guard/voip/auth/page',
    { params },
  );
}

/** 通话记录分页（状态/方向/设备过滤可选） */
export function getVoipCallPage(params: {
  direction?: number;
  hubDeviceId?: number;
  pageNo: number;
  pageSize: number;
  status?: number;
}) {
  return requestClient.get<GuardVoipApi.Page<GuardVoipApi.VoipCall>>(
    '/guard/voip/call/page',
    { params },
  );
}
