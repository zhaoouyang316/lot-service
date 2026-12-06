import type { VbenFormSchema } from '#/adapter/form';
import type { VxeTableGridOptions } from '#/adapter/vxe-table';
import type { IotYunfanApi } from '#/api/iot/yunfan';

import { z } from '#/adapter/form';

/**
 * 云帆设备列表页表单/列定义（镜像维森 weisensing device/data.ts，IMEI 替代 SC）。
 *
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone。
 * IMEI 正则与后端 YunfanDeviceCreateReqVO / YunfanCommandService 下发校验一致，避免录入/下发口径不一。
 */

/** 录入云帆设备表单字段（IMEI + 产品；deviceName 缺省取 IMEI） */
export function useDeviceFormSchema(): VbenFormSchema[] {
  return [
    {
      fieldName: 'productId',
      label: '产品',
      component: 'ApiSelect',
      componentProps: {
        api: async () => {
          // 复用产品 simple 列表（云帆产品过滤在运行时/后端进行，避免耦合 simple 接口字段）
          const { getSimpleProductList } =
            await import('#/api/iot/product/product');
          return getSimpleProductList();
        },
        labelField: 'name',
        valueField: 'id',
        placeholder: '请选择云帆产品（直连设备类型）',
      },
      rules: 'required',
      help: '产品需为「云帆瑞达」协议（yunfan）的直连设备产品，否则保存将被拒绝',
    },
    {
      fieldName: 'imei',
      label: '设备 IMEI',
      component: 'Input',
      componentProps: {
        placeholder: '请输入设备 IMEI（机身标签）',
        maxlength: 128,
      },
      rules: z
        .string()
        .min(1, 'IMEI 不能为空')
        .max(128, 'IMEI 不超过 128 位')
        .regex(/^[A-Za-z0-9_.:-]+$/, 'IMEI 格式非法'),
      help: '设备唯一标识（external_device_id）：云帆设备上电后按 IMEI 自动识别',
    },
    {
      fieldName: 'deviceName',
      label: '设备名称',
      component: 'Input',
      componentProps: {
        placeholder: '可空，缺省取 IMEI',
      },
      rules: z
        .string()
        .max(64, '设备名称不能超过 64 个字符')
        .optional()
        .nullable()
        .or(z.literal('')),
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
      fieldName: 'imei',
      label: 'IMEI',
      component: 'Input',
      componentProps: {
        placeholder: '请输入 IMEI',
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
export function useGridColumns(): VxeTableGridOptions<IotYunfanApi.Device>['columns'] {
  return [
    {
      field: 'imei',
      title: 'IMEI',
      minWidth: 160,
      slots: { default: 'imei' },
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
      title: '在线状态',
      width: 100,
      slots: { default: 'online' },
    },
    {
      field: 'productKey',
      title: '产品 Key',
      minWidth: 140,
    },
    {
      field: 'onlineTime',
      title: '最后上线',
      minWidth: 170,
      formatter: 'formatDateTime',
    },
    {
      field: 'createTime',
      title: '创建时间',
      minWidth: 170,
      formatter: 'formatDateTime',
    },
    {
      title: '操作',
      width: 250,
      fixed: 'right',
      slots: { default: 'actions' },
    },
  ];
}
