import type { PageParam, PageResult } from '@vben/request';

import { requestClient } from '#/api/request';

export namespace GuardDeviceAssignmentApi {
  /** 守护对象（member-guard 视图，含守护级已绑定设备） */
  export interface Subject {
    subjectId: string;
    subjectName: string;
    owner: boolean;
    role?: null | string;
    enabled?: boolean | null;
    createTime?: number;
    /** 守护对象绑定的老人主控设备ID（创建时录入） */
    hubDeviceId?: null | number;
    devices: Device[];
  }

  /** 守护下已绑定的设备（member-guard 内嵌） */
  export interface Device {
    deviceId: string;
    deviceName: string;
    serialNo?: null | string;
    state?: null | number;
    hubDeviceId?: null | number;
  }

  /** 主控下的设备（subject/devices 分页行，bound=是否已绑定到该守护） */
  export interface HubDevice {
    deviceId: string;
    deviceName: string;
    deviceType?: null | number;
    state?: null | number;
    serialNo?: null | string;
    bound: boolean;
  }

  /** 模糊搜索候选设备（绑定弹窗下拉行） */
  export interface DeviceBrief {
    deviceId: string;
    deviceName: string;
    deviceType?: null | number;
    serialNo?: null | string;
    templateKey?: null | string;
  }

  /** 创建守护对象（归属该会员，可选主控设备ID） */
  export interface CreateMemberSubjectReqVO {
    memberId: number;
    name?: string;
    hubDeviceId?: number;
  }

  /** 给守护对象绑定设备（手输设备编号：标签 SN 可含字母，纯数字兼容平台 ID） */
  export interface AssignReqVO {
    deviceId: string;
    subjectId: string;
  }
}

/** 查询会员的守护对象列表（含每个守护下的已绑定设备） */
export function getMemberGuard(memberId: number) {
  return requestClient.get<{ list: GuardDeviceAssignmentApi.Subject[] }>(
    '/guard/device-assignment/member-guard',
    { params: { memberId } },
  );
}

/** 创建守护对象（归属该会员 + 可选老人主控设备ID，服务端自动授予 OWNER） */
export function createMemberSubject(
  data: GuardDeviceAssignmentApi.CreateMemberSubjectReqVO,
) {
  return requestClient.post<string>(
    '/guard/device-assignment/subject/create-member',
    data,
  );
}

/** 按守护对象分页查询其主控下的设备 */
export function getSubjectDevices(params: PageParam & { subjectId: string }) {
  return requestClient.get<
    PageResult<GuardDeviceAssignmentApi.HubDevice> & {
      hubDeviceId?: null | number;
    }
  >('/guard/device-assignment/subject/devices', { params });
}

/** 模糊搜索设备（绑定弹窗下拉回显；匹配标签 SN/设备名/ID，后端 IoT 契约 LIKE 查询） */
export function searchGuardDevices(keyword: string) {
  return requestClient.get<GuardDeviceAssignmentApi.DeviceBrief[]>(
    '/guard/device-assignment/device/search',
    { params: { keyword } },
  );
}

/** 给守护对象绑定设备（对齐小程序添加设备：设备同步认领到会员名下；换绑后写覆盖） */
export function assignDevice(data: GuardDeviceAssignmentApi.AssignReqVO) {
  return requestClient.post<boolean>('/guard/device-assignment/assign', data);
}

/** 重命名守护对象（同名校验限定在同会员下） */
export function renameSubject(subjectId: string, name: string) {
  return requestClient.post<boolean>(
    '/guard/device-assignment/subject/rename',
    { name },
    { params: { subjectId } },
  );
}
