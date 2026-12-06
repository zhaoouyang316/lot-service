<script lang="ts" setup>
import type { VxeTableGridOptions } from '#/adapter/vxe-table';
import type { IoTOtaDeviceApi } from '#/api/iot/ota/device';

import { useRouter } from 'vue-router';

import { Page, useVbenModal } from '@vben/common-ui';

import { message, Tag } from 'antdv-next';

import { ACTION_ICON, TableAction, useVbenVxeGrid } from '#/adapter/vxe-table';
import { getOtaDevicePage, triggerOtaDeviceCheck } from '#/api/iot/ota/device';

import {
  getProductName,
  getUpgradeStateConfig,
  loadProductList,
  useGridColumns,
  useGridFormSchema,
} from './data';
import OtaDeviceHistoryModal from './modules/history-modal.vue';
import OtaDeviceFirmwareForm from './modules/register-firmware.vue';
import OtaDeviceUpgradeForm from './modules/upgrade-form.vue';

const { push } = useRouter();

const [FirmwareModal, firmwareModalApi] = useVbenModal({
  connectedComponent: OtaDeviceFirmwareForm,
  destroyOnClose: true,
});
const [UpgradeModal, upgradeModalApi] = useVbenModal({
  connectedComponent: OtaDeviceUpgradeForm,
  destroyOnClose: true,
});
const [HistoryModal, historyModalApi] = useVbenModal({
  connectedComponent: OtaDeviceHistoryModal,
  destroyOnClose: true,
});

/** 刷新表格 */
function handleRefresh() {
  gridApi.query();
}

/** 登记设备当前固件 */
function handleRegisterFirmware(row: IoTOtaDeviceApi.Device) {
  firmwareModalApi
    .setData({
      deviceId: row.id,
      productId: row.productId,
      currentFirmwareId: row.currentFirmwareId,
    })
    .open();
}

/** 发起升级（创建单设备升级任务） */
function handleUpgrade(row: IoTOtaDeviceApi.Device) {
  upgradeModalApi
    .setData({
      deviceId: row.id,
      deviceName: row.deviceName,
      productId: row.productId,
      latestFirmwareId: row.latestFirmwareId,
      latestFirmwareVersion: row.latestFirmwareVersion,
    })
    .open();
}

/** 查看升级历史 */
function handleHistory(row: IoTOtaDeviceApi.Device) {
  historyModalApi
    .setData({ deviceId: row.id, deviceName: row.deviceName })
    .open();
}

/** 触发 OTA 版本检查 */
async function handleTriggerCheck(row: IoTOtaDeviceApi.Device) {
  await triggerOtaDeviceCheck(row.id!);
  message.success(`已触发设备(${row.deviceName})的版本检查`);
  handleRefresh();
}

/** 跳转到产品详情 */
function handleOpenProductDetail(productId: number) {
  push({ name: 'IoTProductDetail', params: { id: productId } });
}

const [Grid, gridApi] = useVbenVxeGrid({
  formOptions: {
    schema: useGridFormSchema(),
  },
  gridOptions: {
    columns: useGridColumns(),
    height: 'auto',
    keepSource: true,
    proxyConfig: {
      ajax: {
        query: async ({ page }, formValues) => {
          await loadProductList();
          return await getOtaDevicePage({
            pageNo: page.currentPage,
            pageSize: page.pageSize,
            ...formValues,
          });
        },
      },
    },
    rowConfig: {
      keyField: 'id',
      isHover: true,
    },
    toolbarConfig: {
      refresh: true,
      search: true,
    },
  } as VxeTableGridOptions<IoTOtaDeviceApi.Device>,
});
</script>

<template>
  <Page auto-content-height>
    <FirmwareModal @success="handleRefresh" />
    <UpgradeModal @success="handleRefresh" />
    <HistoryModal @cancel-success="handleRefresh" />
    <Grid table-title="OTA 设备列表">
      <!-- 所属产品列：点击跳产品详情 -->
      <template #productName="{ row }">
        <a
          v-if="row.productId && getProductName(row.productId) !== '-'"
          class="cursor-pointer text-primary hover:underline"
          @click="handleOpenProductDetail(row.productId)"
        >
          {{ getProductName(row.productId) }}
        </a>
        <span v-else class="text-gray-400">-</span>
      </template>
      <!-- 升级状态列 -->
      <template #upgradeState="{ row }">
        <Tag
          :color="getUpgradeStateConfig(row.upgradeState)?.color || 'default'"
        >
          {{ getUpgradeStateConfig(row.upgradeState)?.label || '-' }}
        </Tag>
      </template>
      <template #actions="{ row }">
        <TableAction
          :actions="[
            {
              label: '登记固件',
              type: 'link',
              icon: ACTION_ICON.EDIT,
              auth: ['iot:ota-device:update'],
              ifShow: [0, 1, 2].includes(row.upgradeState!),
              onClick: handleRegisterFirmware.bind(null, row),
            },
            {
              label: '发起升级',
              type: 'link',
              icon: ACTION_ICON.ADD,
              auth: ['iot:ota-task:create'],
              ifShow: [0, 1].includes(row.upgradeState!),
              onClick: handleUpgrade.bind(null, row),
            },
            {
              label: '升级历史',
              type: 'link',
              icon: ACTION_ICON.VIEW,
              auth: ['iot:ota-task-record:query'],
              onClick: handleHistory.bind(null, row),
            },
            {
              label: '触发检查',
              type: 'link',
              icon: ACTION_ICON.REFRESH,
              auth: ['iot:ota-device:trigger'],
              popConfirm: {
                title: `确认触发设备(${row.deviceName})的 OTA 版本检查吗？落后时会自动创建升级任务并推送`,
                confirm: handleTriggerCheck.bind(null, row),
              },
            },
          ]"
        />
      </template>
    </Grid>
  </Page>
</template>
