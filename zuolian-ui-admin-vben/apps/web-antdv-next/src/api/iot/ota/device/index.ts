import type { PageParam, PageResult } from '@vben/request';

import { requestClient } from '#/api/request';

export namespace IoTOtaDeviceApi {
  /** IoT OTA 设备（升级视图：升级状态为后端计算值） */
  export interface Device {
    id?: number;
    deviceName?: string;
    nickname?: string;
    state?: number;
    productId?: number;
    currentFirmwareId?: number;
    currentFirmwareVersion?: string;
    latestFirmwareId?: number;
    latestFirmwareVersion?: string;
    upgradeState?: number;
    recordId?: number;
    recordTaskId?: number;
    recordStatus?: number;
    recordProgress?: number;
    recordTargetVersion?: string;
    recordUpdateTime?: Date;
  }

  /** 登记设备当前固件的参数 */
  export interface FirmwareUpdateParam {
    deviceId: number;
    firmwareId: number;
  }
}

/** 查询 OTA 设备分页（含固件比对信息） */
export function getOtaDevicePage(params: PageParam) {
  return requestClient.get<PageResult<IoTOtaDeviceApi.Device>>(
    '/iot/ota/device/page',
    { params },
  );
}

/** 登记设备当前固件（写 iot_device.firmwareId） */
export function updateOtaDeviceFirmware(
  data: IoTOtaDeviceApi.FirmwareUpdateParam,
) {
  return requestClient.put('/iot/ota/device/update-firmware', data);
}

/** 触发设备 OTA 版本检查（复用 version_report 处理链路） */
export function triggerOtaDeviceCheck(id: number) {
  return requestClient.post(`/iot/ota/device/trigger-check?id=${id}`);
}
