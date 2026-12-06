<script lang="ts" setup>
import type { PageParam } from '@vben/request';

import type { VxeTableGridOptions } from '#/adapter/vxe-table';
import type { IotYunfanApi } from '#/api/iot/yunfan';

import { useRouter } from 'vue-router';

import { Page, useVbenModal } from '@vben/common-ui';

import { ElButton, ElLoading, ElMessage, ElTag } from 'element-plus';

import { TableAction, useVbenVxeGrid } from '#/adapter/vxe-table';
import {
  deleteYunfanDevice,
  getYunfanDevicePage,
  syncYunfanModel,
} from '#/api/iot/yunfan';
import { $t } from '#/locales';

import { useGridColumns, useGridFormSchema } from './data';
import DeviceForm from './modules/device-form.vue';

/**
 * 云帆设备列表页（菜单 IotYunfanDevice，component iot/yunfan/device/index）。
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone。
 * 分类「云帆」产品过滤；行内「维护」跳转隐藏路由 IotYunfanDeviceMaintenance（05 §1.4）；
 * 「同步物模型」为产品级模板补齐（deviceType=0 专属端点，复用 iot:thing-model:create 权限）。
 */
type TagType = 'danger' | 'info' | 'primary' | 'success' | 'warning';

const router = useRouter();

const [DeviceFormModal, deviceFormModalApi] = useVbenModal({
  connectedComponent: DeviceForm,
  destroyOnClose: true,
});

const [Grid, gridApi] = useVbenVxeGrid({
  formOptions: {
    schema: useGridFormSchema(),
  },
  gridOptions: {
    columns: useGridColumns(),
    height: 'auto',
    keepSource: true,
    pagerConfig: {
      pageSize: 10,
    },
    proxyConfig: {
      ajax: {
        query: async (
          {
            page,
          }: {
            page: { currentPage: number; pageSize: number };
          },
          formValues,
        ) => {
          return await getYunfanDevicePage({
            pageNo: page.currentPage,
            pageSize: page.pageSize,
            ...formValues,
          } as PageParam);
        },
      },
    },
    rowConfig: {
      keyField: 'id',
      isHover: true,
    },
    toolbarConfig: {
      refresh: true,
    },
  } as VxeTableGridOptions<IotYunfanApi.Device>,
});

/** 设备状态展示（0 未激活 / 1 在线 / 2 离线，派生自 device.state） */
const stateText: Record<number, string> = { 0: '未激活', 1: '在线', 2: '离线' };
const stateColor: Record<number, TagType> = {
  0: 'info',
  1: 'success',
  2: 'danger',
};

/** 跳转云帆设备维护页（隐藏路由，按 deviceId 定位） */
function openMaintenance(row: IotYunfanApi.Device) {
  router.push({
    name: 'IotYunfanDeviceMaintenance',
    query: { deviceId: row.id },
  });
}

/** 设备编辑（身份字段不可改） */
function handleEditDevice(row: IotYunfanApi.Device) {
  deviceFormModalApi.setData(row).open();
}

/** 删除设备 */
async function handleDelete(row: IotYunfanApi.Device) {
  const loadingInstance = ElLoading.service({
    text: $t('ui.actionMessage.deleting', [row.deviceName]),
  });
  try {
    await deleteYunfanDevice(row.id!);
    ElMessage.success($t('ui.actionMessage.deleteSuccess', [row.deviceName]));
    gridApi.query();
  } finally {
    loadingInstance.close();
  }
}

/** 同步物模型模板到产品（只补齐缺失属性，不删除任何时序数据） */
async function handleSyncModel(row: IotYunfanApi.Device) {
  const result = await syncYunfanModel(row.productId!);
  ElMessage.success(
    `物模型同步完成：${result.templateName ?? '跌倒探测器'}，新增 ${result.createdCount ?? 0}/${result.totalCount ?? 0} 项`,
  );
}
</script>

<template>
  <Page auto-content-height>
    <DeviceFormModal @success="gridApi.query()" />

    <Grid table-title="云帆设备列表">
      <template #toolbar-actions>
        <ElButton
          type="primary"
          @click="deviceFormModalApi.setData(null).open()"
        >
          录入设备
        </ElButton>
      </template>
      <template #imei="{ row }">
        <a class="cursor-pointer text-primary" @click="openMaintenance(row)">
          {{ row.imei }}
        </a>
      </template>
      <template #online="{ row }">
        <ElTag :type="stateColor[row.state ?? 0] || 'info'">
          {{ stateText[row.state ?? 0] || '未知' }}
        </ElTag>
      </template>
      <template #actions="{ row }">
        <TableAction
          :actions="[
            {
              label: '维护',
              type: 'primary',
              link: true,
              icon: 'ant-design:tool-outlined',
              auth: ['iot:yunfan-device:query'],
              onClick: openMaintenance.bind(null, row),
            },
            {
              label: '同步物模型',
              type: 'primary',
              link: true,
              auth: ['iot:thing-model:create'],
              popConfirm: {
                title: `确认同步云帆物模型模板到产品 #${row.productId} 吗？只补齐缺失属性，不删除时序数据`,
                confirm: handleSyncModel.bind(null, row),
              },
            },
            {
              label: $t('common.edit'),
              type: 'primary',
              link: true,
              auth: ['iot:yunfan-device:update'],
              onClick: handleEditDevice.bind(null, row),
            },
            {
              label: $t('common.delete'),
              type: 'danger',
              link: true,
              auth: ['iot:yunfan-device:delete'],
              popConfirm: {
                title: $t('ui.actionMessage.deleteConfirm', [row.deviceName]),
                confirm: handleDelete.bind(null, row),
              },
            },
          ]"
        />
      </template>
    </Grid>
  </Page>
</template>
