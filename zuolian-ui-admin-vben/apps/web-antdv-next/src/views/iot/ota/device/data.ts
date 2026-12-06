import type { VbenFormSchema } from '#/adapter/form';
import type { VxeTableGridOptions } from '#/adapter/vxe-table';
import type { IotProductApi } from '#/api/iot/product/product';

import { DICT_TYPE } from '@vben/constants';

import { getSimpleProductList } from '#/api/iot/product/product';

/** 关联数据 */
let productList: IotProductApi.Product[] = [];
export async function loadProductList() {
  productList = await getSimpleProductList();
}

/** 根据产品 ID 取产品名称 */
export function getProductName(productId?: number): string {
  if (!productId) {
    return '-';
  }
  return productList.find((product) => product.id === productId)?.name || '-';
}

/** OTA 设备升级状态（后端 IotOtaDeviceUpgradeStateEnum 镜像：设备固件 vs 产品最新固件的计算值） */
export const IoTOtaDeviceUpgradeStateEnum = {
  UNREGISTERED: { label: '未登记固件', value: 0, color: 'default' },
  PENDING: { label: '待升级', value: 1, color: 'warning' },
  LATEST: { label: '已是最新', value: 2, color: 'success' },
  UPGRADING: { label: '升级中', value: 3, color: 'processing' },
  NO_FIRMWARE: { label: '产品无固件', value: 4, color: 'default' },
};

export const upgradeStateOptions = Object.values(
  IoTOtaDeviceUpgradeStateEnum,
).map((state) => ({ label: state.label, value: state.value }));

/** 升级状态值转配置（label/color） */
export function getUpgradeStateConfig(upgradeState?: number) {
  return Object.values(IoTOtaDeviceUpgradeStateEnum).find(
    (item) => item.value === upgradeState,
  );
}

/** 列表的搜索表单 */
export function useGridFormSchema(): VbenFormSchema[] {
  return [
    {
      fieldName: 'productId',
      label: '产品',
      component: 'ApiSelect',
      componentProps: {
        api: getSimpleProductList,
        labelField: 'name',
        valueField: 'id',
        placeholder: '请选择产品',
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
    {
      fieldName: 'nickname',
      label: '备注名称',
      component: 'Input',
      componentProps: {
        placeholder: '请输入备注名称',
        allowClear: true,
      },
    },
    {
      fieldName: 'upgradeState',
      label: '升级状态',
      component: 'Select',
      componentProps: {
        options: upgradeStateOptions,
        placeholder: '选升级状态需先选产品',
        allowClear: true,
      },
    },
  ];
}

/** 列表的字段 */
export function useGridColumns(): VxeTableGridOptions['columns'] {
  return [
    {
      field: 'id',
      title: '设备编号',
      width: 90,
      align: 'center',
    },
    {
      field: 'deviceName',
      title: '设备名称',
      minWidth: 130,
      align: 'center',
    },
    {
      field: 'nickname',
      title: '备注名称',
      minWidth: 120,
      align: 'center',
      formatter: ({ row }) => row.nickname || '-',
    },
    {
      field: 'productId',
      title: '所属产品',
      minWidth: 140,
      align: 'center',
      slots: { default: 'productName' },
    },
    {
      field: 'currentFirmwareVersion',
      title: '当前版本',
      width: 110,
      align: 'center',
      formatter: ({ row }) => row.currentFirmwareVersion || '未登记',
    },
    {
      field: 'latestFirmwareVersion',
      title: '最新版本',
      width: 110,
      align: 'center',
      formatter: ({ row }) => row.latestFirmwareVersion || '-',
    },
    {
      field: 'upgradeState',
      title: '升级状态',
      width: 110,
      align: 'center',
      slots: { default: 'upgradeState' },
    },
    {
      field: 'recordTargetVersion',
      title: '进行中升级',
      width: 130,
      align: 'center',
      formatter: ({ row }) =>
        row.recordTargetVersion
          ? `${row.recordTargetVersion}（${row.recordProgress || 0}%）`
          : '-',
    },
    {
      field: 'state',
      title: '在线状态',
      width: 90,
      align: 'center',
      cellRender: {
        name: 'CellDict',
        props: { type: DICT_TYPE.IOT_DEVICE_STATE },
      },
    },
    {
      title: '操作',
      width: 320,
      fixed: 'right',
      align: 'center',
      slots: { default: 'actions' },
    },
  ];
}
