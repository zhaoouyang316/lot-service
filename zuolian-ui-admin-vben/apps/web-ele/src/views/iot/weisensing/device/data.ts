import type { VbenFormSchema } from '#/adapter/form';
import type { VxeTableGridOptions } from '#/adapter/vxe-table';
import type { IotWeisensingApi } from '#/api/iot/weisensing';

import { z } from '#/adapter/form';

/** 录入维森设备表单字段 */
export function useDeviceFormSchema(): VbenFormSchema[] {
  return [
    {
      fieldName: 'productId',
      label: '产品',
      component: 'ApiSelect',
      componentProps: {
        api: async () => {
          // 复用产品 simple 列表（表单过滤 weisensing 产品在运行时进行，避免耦合 simple 接口字段）
          const { getSimpleProductList } =
            await import('#/api/iot/product/product');
          return getSimpleProductList();
        },
        labelField: 'name',
        valueField: 'id',
        placeholder: '请选择维森产品（直连设备类型）',
      },
      rules: 'required',
      help: '产品需为「维森感知」协议的直连设备产品，否则保存将被拒绝',
    },
    {
      fieldName: 'sc',
      label: 'SC 编号',
      component: 'Input',
      componentProps: {
        placeholder: '请输入设备 SC 编号（机身标签）',
        maxlength: 10,
      },
      rules: z
        .string()
        .min(1, 'SC 编号不能为空')
        .max(10, 'SC 编号不超过 10 位')
        .regex(/^\d+$/, 'SC 编号为纯数字（4B 小端无符号十进制）'),
      help: '设备唯一标识：设备上电后按帧头 SC 识别；SC 与设备机身标签一致',
    },
    {
      fieldName: 'deviceName',
      label: '设备名称',
      component: 'Input',
      componentProps: {
        placeholder: '例如：张爷爷床垫',
      },
      rules: z
        .string()
        .min(2, '设备名称不能少于 2 个字符')
        .max(64, '设备名称不能超过 64 个字符'),
    },
    {
      fieldName: 'nickname',
      label: '备注昵称',
      component: 'Input',
      componentProps: {
        placeholder: '例如：302 房间',
      },
      rules: z
        .string()
        .max(64, '备注昵称不能超过 64 个字符')
        .optional()
        .nullable()
        .or(z.literal('')),
    },
  ];
}

/** 设备列表搜索表单 */
export function useGridFormSchema(): VbenFormSchema[] {
  return [
    {
      fieldName: 'scCode',
      label: 'SC 编号',
      component: 'Input',
      componentProps: {
        placeholder: '请输入 SC 编号',
        allowClear: true,
      },
    },
    {
      fieldName: 'deviceName',
      label: '设备名称',
      component: 'Input',
      componentProps: {
        placeholder: '请输入设备名称',
        allowClear: true,
      },
    },
  ];
}

/** 设备列表字段 */
export function useGridColumns(): VxeTableGridOptions<IotWeisensingApi.Device>['columns'] {
  return [
    { type: 'checkbox', width: 40 },
    {
      field: 'scCode',
      title: 'SC 编号',
      minWidth: 120,
      slots: { default: 'scCode' },
    },
    {
      field: 'deviceName',
      title: '设备名称',
      minWidth: 140,
    },
    {
      field: 'nickname',
      title: '备注昵称',
      minWidth: 120,
    },
    {
      field: 'online',
      title: 'TCP 在线',
      width: 90,
      slots: { default: 'online' },
    },
    {
      field: 'appVersionText',
      title: '固件版本',
      minWidth: 130,
      slots: { default: 'appVersionText' },
    },
    {
      field: 'lastHeartbeatTime',
      title: '最后心跳',
      minWidth: 170,
      formatter: 'formatDateTime',
    },
    {
      field: 'serverAddress',
      title: '连接服务器',
      minWidth: 180,
      slots: { default: 'serverAddress' },
    },
    {
      title: '操作',
      width: 180,
      fixed: 'right',
      slots: { default: 'actions' },
    },
  ];
}

/** 告警记录字段 */
export function useAlarmGridColumns(): VxeTableGridOptions<IotWeisensingApi.AlarmRecord>['columns'] {
  return [
    {
      field: 'alarmType',
      title: '告警类型',
      width: 110,
      slots: { default: 'alarmType' },
    },
    {
      field: 'alarmLevel',
      title: '级别',
      width: 80,
      slots: { default: 'alarmLevel' },
    },
    {
      field: 'deviceTime',
      title: '设备时间',
      minWidth: 170,
      formatter: 'formatDateTime',
    },
    {
      field: 'handleStatus',
      title: '处理状态',
      width: 90,
      slots: { default: 'handleStatus' },
    },
    {
      field: 'handler',
      title: '处理人',
      minWidth: 100,
    },
    {
      field: 'handleRemark',
      title: '处理备注',
      minWidth: 140,
    },
    {
      field: 'createTime',
      title: '入库时间',
      minWidth: 170,
      formatter: 'formatDateTime',
    },
    {
      title: '操作',
      width: 90,
      fixed: 'right',
      slots: { default: 'alarmActions' },
    },
  ];
}

/** 命令日志字段 */
export function useCommandGridColumns(): VxeTableGridOptions<IotWeisensingApi.CommandLog>['columns'] {
  return [
    {
      field: 'commandName',
      title: '命令',
      minWidth: 130,
    },
    {
      field: 'status',
      title: '状态',
      width: 100,
      slots: { default: 'commandStatus' },
    },
    {
      field: 'error',
      title: '错误/备注',
      minWidth: 200,
    },
    {
      field: 'retryCount',
      title: '重试',
      width: 60,
    },
    {
      field: 'createTime',
      title: '下发时间',
      minWidth: 170,
      formatter: 'formatDateTime',
    },
    {
      field: 'ackTime',
      title: '应答时间',
      minWidth: 170,
      formatter: 'formatDateTime',
    },
  ];
}

/** 固件库字段 */
export function useFirmwareGridColumns(): VxeTableGridOptions<IotWeisensingApi.Firmware>['columns'] {
  return [
    {
      field: 'id',
      title: '编号',
      width: 70,
    },
    {
      field: 'versionText',
      title: '版本',
      minWidth: 120,
      slots: { default: 'versionText' },
    },
    {
      field: 'versionRaw',
      title: '原始版本值',
      width: 110,
    },
    {
      field: 'fileSize',
      title: '大小',
      width: 90,
      slots: { default: 'fileSize' },
    },
    {
      field: 'packNum',
      title: '包数',
      width: 80,
      slots: { default: 'packNum' },
    },
    {
      field: 'sha256',
      title: 'SHA-256',
      minWidth: 150,
      slots: { default: 'sha256' },
    },
    {
      field: 'status',
      title: '状态',
      width: 90,
      slots: { default: 'firmwareStatus' },
    },
    {
      field: 'remark',
      title: '备注',
      minWidth: 120,
    },
    {
      field: 'createTime',
      title: '上传时间',
      minWidth: 170,
      formatter: 'formatDateTime',
    },
    {
      title: '操作',
      width: 170,
      fixed: 'right',
      slots: { default: 'firmwareActions' },
    },
  ];
}

/** OTA 升级会话字段 */
export function useOtaGridColumns(): VxeTableGridOptions<IotWeisensingApi.OtaSession>['columns'] {
  return [
    {
      field: 'id',
      title: '会话',
      width: 70,
    },
    {
      field: 'deviceId',
      title: '设备',
      width: 100,
      slots: { default: 'otaDevice' },
    },
    {
      field: 'firmwareId',
      title: '固件',
      width: 90,
      slots: { default: 'otaFirmware' },
    },
    {
      field: 'status',
      title: '状态',
      width: 120,
      slots: { default: 'otaStatus' },
    },
    {
      field: 'currentPack',
      title: '进度',
      width: 90,
      slots: { default: 'otaProgress' },
    },
    {
      field: 'triggerMode',
      title: '触发',
      width: 90,
      slots: { default: 'otaTrigger' },
    },
    {
      field: 'retryCount',
      title: '重试',
      width: 60,
    },
    {
      field: 'error',
      title: '失败原因',
      minWidth: 160,
    },
    {
      field: 'startTime',
      title: '开始时间',
      minWidth: 170,
      formatter: 'formatDateTime',
    },
    {
      field: 'finishTime',
      title: '结束时间',
      minWidth: 170,
      formatter: 'formatDateTime',
    },
    {
      title: '操作',
      width: 90,
      fixed: 'right',
      slots: { default: 'otaActions' },
    },
  ];
}
