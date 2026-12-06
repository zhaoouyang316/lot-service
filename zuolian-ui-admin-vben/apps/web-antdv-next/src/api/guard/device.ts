import { requestClient } from '#/api/request';

export namespace GuardDeviceApi {
  /** 模糊搜索候选设备（绑定弹窗下拉行） */
  export interface DeviceBrief {
    deviceId: string;
    deviceName: string;
    deviceType: null | number;
    serialNo: null | string;
    templateKey: null | string;
  }
  /** 会员守护：家庭角色 */
  export interface SubjectGuard {
    subjectId: string;
    subjectName: string;
    owner: boolean;
    role: null | string;
    enabled: boolean | null;
    createTime: null | number;
    hubDeviceId: null | number;
    devices: SubjectGuardDevice[];
  }

  /** 家庭角色绑定的设备 */
  export interface SubjectGuardDevice {
    deviceId: string;
    deviceName: string;
    hubDeviceId: null | string;
    serialNo: null | string;
    state: null | number;
  }

  /** 主控下的设备（subject/devices 分页行，bound=是否已绑定到该守护） */
  export interface HubDevice {
    bound: boolean;
    deviceId: string;
    deviceName: string;
    deviceType: null | number;
    serialNo: null | string;
    state: null | number;
  }
}

/** 查询会员的守护家庭/角色及其绑定的设备 */
export function getMemberGuard(memberId: number) {
  return requestClient.get<{ list: GuardDeviceApi.SubjectGuard[] }>(
    `/guard/device-assignment/member-guard?memberId=${memberId}`,
  );
}

/** 创建守护对象（归属该会员 + 可选老人主控设备ID，服务端自动授予 OWNER） */
export function createMemberSubject(data: {
  hubDeviceId?: number;
  memberId: number;
  name?: string;
}) {
  return requestClient.post<string>(
    '/guard/device-assignment/subject/create-member',
    data,
  );
}

/** 重命名守护对象（同会员下不可重名） */
export function renameSubject(name: string, subjectId: string) {
  return requestClient.post<boolean>(
    `/guard/device-assignment/subject/rename?subjectId=${subjectId}`,
    { name },
  );
}

/** 修改守护对象的主控设备ID（null 清除；已绑定行级联同步） */
export function updateSubjectHub(
  hubDeviceId: null | number,
  subjectId: string,
) {
  return requestClient.post<boolean>(
    '/guard/device-assignment/subject/update-hub',
    { hubDeviceId, subjectId },
  );
}

/** 按守护对象分页查询其主控下的设备（bound=是否已绑定） */
export function getSubjectDevices(params: {
  pageNo: number;
  pageSize: number;
  subjectId: string;
}) {
  return requestClient.get<{
    hubDeviceId: null | number;
    list: GuardDeviceApi.HubDevice[];
    total: number;
  }>(
    `/guard/device-assignment/subject/devices?subjectId=${params.subjectId}&pageNo=${params.pageNo}&pageSize=${params.pageSize}`,
  );
}

/** 模糊搜索设备（绑定弹窗下拉回显；匹配标签 SN/设备名/ID，后端 IoT 契约 LIKE 查询） */
export function searchGuardDevices(keyword: string) {
  return requestClient.get<GuardDeviceApi.DeviceBrief[]>(
    '/guard/device-assignment/device/search',
    { params: { keyword } },
  );
}

/** 绑定设备到守护对象（手输设备编号：标签 SN 优先解析，纯数字兼容平台 ID；对齐小程序：同步认领到会员名下） */
export function assignDevice(data: { deviceId: string; subjectId: string }) {
  return requestClient.post<boolean>('/guard/device-assignment/assign', data);
}

/** 解绑设备（设备有进行中的检测时后端拒绝） */
export function unassignDevice(data: { deviceId: number; subjectId: string }) {
  return requestClient.post<boolean>('/guard/device-assignment/unassign', data);
}
