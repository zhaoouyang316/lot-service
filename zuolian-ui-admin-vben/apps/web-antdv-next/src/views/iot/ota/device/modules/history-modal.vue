<script lang="ts" setup>
import type { VxeTableGridOptions } from '#/adapter/vxe-table';
import type { IoTOtaTaskRecordApi } from '#/api/iot/ota/task/record';

import { ref } from 'vue';

import { useVbenModal } from '@vben/common-ui';
import { DICT_TYPE, IoTOtaTaskRecordStatusEnum } from '@vben/constants';

import { message } from 'antdv-next';

import { ACTION_ICON, TableAction, useVbenVxeGrid } from '#/adapter/vxe-table';
import {
  cancelOtaTaskRecord,
  getOtaTaskRecordPage,
} from '#/api/iot/ota/task/record';
import { $t } from '#/locales';

const emit = defineEmits(['cancelSuccess']);

const deviceName = ref('');

const [Modal, modalApi] = useVbenModal({
  async onOpenChange(isOpen: boolean) {
    if (!isOpen) {
      return;
    }
    const data = modalApi.getData() as {
      deviceId: number;
      deviceName?: string;
    };
    deviceName.value = data?.deviceName || '';
    await gridApi.query();
  },
});

/** 取消单条记录的升级 */
async function handleCancelUpgrade(record: IoTOtaTaskRecordApi.TaskRecord) {
  await cancelOtaTaskRecord(record.id!);
  message.success('取消成功');
  await gridApi.query();
  emit('cancelSuccess');
}

const [Grid, gridApi] = useVbenVxeGrid({
  gridOptions: {
    columns: [
      {
        field: 'firmwareVersion',
        title: '目标版本',
        width: 110,
        align: 'center',
        formatter: ({ row }) => row.firmwareVersion || '-',
      },
      {
        field: 'fromFirmwareVersion',
        title: '来源版本',
        width: 110,
        align: 'center',
        formatter: ({ row }) => row.fromFirmwareVersion || '未登记',
      },
      {
        field: 'status',
        title: '升级状态',
        width: 110,
        align: 'center',
        cellRender: {
          name: 'CellDict',
          props: { type: DICT_TYPE.IOT_OTA_TASK_RECORD_STATUS },
        },
      },
      {
        field: 'progress',
        title: '升级进度',
        width: 100,
        align: 'center',
        formatter: ({ row }) => `${row.progress || 0}%`,
      },
      {
        field: 'description',
        title: '状态描述',
        minWidth: 150,
        align: 'center',
        showOverflow: 'tooltip',
      },
      {
        field: 'updateTime',
        title: '更新时间',
        width: 170,
        align: 'center',
        formatter: 'formatDateTime',
      },
      {
        title: '操作',
        width: 80,
        fixed: 'right',
        align: 'center',
        slots: { default: 'actions' },
      },
    ],
    height: 400,
    rowConfig: {
      keyField: 'id',
      isHover: true,
    },
    pagerConfig: {
      enabled: true,
    },
    proxyConfig: {
      ajax: {
        query: async ({ page }) => {
          const data = modalApi.getData() as { deviceId?: number };
          if (!data?.deviceId) {
            return { list: [], total: 0 };
          }
          return await getOtaTaskRecordPage({
            pageNo: page.currentPage,
            pageSize: page.pageSize,
            deviceId: data.deviceId,
          });
        },
      },
    },
    toolbarConfig: {
      enabled: false,
    },
  } as VxeTableGridOptions<IoTOtaTaskRecordApi.TaskRecord>,
});
</script>

<template>
  <Modal class="w-3/5" :title="`${deviceName} 升级历史`">
    <Grid>
      <template #actions="{ row }">
        <TableAction
          :actions="[
            {
              label: $t('common.cancel'),
              type: 'link',
              danger: true,
              icon: ACTION_ICON.DELETE,
              auth: ['iot:ota-task-record:cancel'],
              ifShow: [
                IoTOtaTaskRecordStatusEnum.PENDING.value,
                IoTOtaTaskRecordStatusEnum.PUSHED.value,
                IoTOtaTaskRecordStatusEnum.UPGRADING.value,
              ].includes(row.status!),
              popConfirm: {
                title: '确认要取消该条升级记录吗？',
                confirm: handleCancelUpgrade.bind(null, row),
              },
            },
          ]"
        />
      </template>
    </Grid>
  </Modal>
</template>
