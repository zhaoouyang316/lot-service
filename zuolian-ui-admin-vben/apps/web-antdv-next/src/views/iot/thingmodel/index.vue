<script lang="ts" setup>
import type { Ref } from 'vue';

import type { VxeTableGridOptions } from '#/adapter/vxe-table';
import type { IotProductApi } from '#/api/iot/product/product';
import type { ThingModelApi } from '#/api/iot/thingmodel';

import { computed, inject } from 'vue';

import { useVbenModal } from '@vben/common-ui';
import { IOT_PROVIDE_KEY } from '@vben/constants';

import { message } from 'antdv-next';

import { ACTION_ICON, TableAction, useVbenVxeGrid } from '#/adapter/vxe-table';
import { deleteThingModel, getThingModelPage } from '#/api/iot/thingmodel';
import { syncYunfanModel } from '#/api/iot/yunfan';
import { $t } from '#/locales';

import { useGridColumns, useGridFormSchema } from './data';
import { DataDefinition } from './modules/components';
import Form from './modules/form.vue';
import SyncTemplate from './modules/sync-template.vue';
import Tsl from './modules/tsl.vue';

const product = inject<Ref<IotProductApi.Product>>(IOT_PROVIDE_KEY.PRODUCT);
const productId = computed(() => product?.value?.id);

const [FormModal, formModalApi] = useVbenModal({
  connectedComponent: Form,
  destroyOnClose: true,
});

const [TslModal, tslModalApi] = useVbenModal({
  connectedComponent: Tsl,
  destroyOnClose: true,
});

const [SyncTemplateModal, syncTemplateModalApi] = useVbenModal({
  connectedComponent: SyncTemplate,
  destroyOnClose: true,
});

/** 是否为三方设备产品：仅 deviceType=3 展示「同步物模型」入口，其他设备类型保持原有工具栏 */
const isThirdParty = computed(() => product?.value?.deviceType === 3);

/**
 * 是否为云帆产品（分类「云帆」⇔ protocolType=yunfan，deviceType=0 直连）：
 * 展示「同步云帆物模型」入口（固定 FDV6-W 模板，只补齐缺失属性，镜像云帆设备列表页按钮）。
 */
const isYunfan = computed(
  () =>
    product?.value?.deviceType === 0 &&
    product?.value?.protocolType === 'yunfan',
);

/** 同步云帆 FDV6-W 物模型模板到当前产品（产品级，模板固定无需选择弹窗） */
async function handleSyncYunfanModel() {
  const result = await syncYunfanModel(productId.value!);
  message.success(
    `云帆物模型同步完成：${result.templateName ?? '跌倒探测器'}，新增 ${result.createdCount ?? 0}/${result.totalCount ?? 0} 项`,
  );
  handleRefresh();
}

/** 刷新表格 */
function handleRefresh() {
  gridApi.query();
}

/** 新增物模型 */
function handleCreate() {
  formModalApi.setData(null).open();
}

/** 编辑物模型 */
function handleEdit(row: ThingModelApi.ThingModel) {
  formModalApi.setData({ id: row.id }).open();
}

/** 删除物模型 */
async function handleDelete(row: ThingModelApi.ThingModel) {
  const hideLoading = message.loading({
    content: $t('ui.actionMessage.deleting', [row.name]),
    duration: 0,
  });
  try {
    await deleteThingModel(row.id!);
    message.success($t('ui.actionMessage.deleteSuccess', [row.name]));
    handleRefresh();
  } finally {
    hideLoading();
  }
}

/** 打开 TSL 弹窗 */
function handleOpenTsl() {
  tslModalApi.open();
}

/** 打开「同步物模型」弹窗 */
function handleOpenSyncTemplate() {
  syncTemplateModalApi.open();
}

const [Grid, gridApi] = useVbenVxeGrid({
  formOptions: {
    schema: useGridFormSchema(),
  },
  gridOptions: {
    columns: useGridColumns(),
    keepSource: true,
    proxyConfig: {
      ajax: {
        query: async ({ page }, formValues) => {
          return await getThingModelPage({
            pageNo: page.currentPage,
            pageSize: page.pageSize,
            productId: productId.value,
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
  } as VxeTableGridOptions<ThingModelApi.ThingModel>,
});
</script>

<template>
  <div>
    <FormModal @success="handleRefresh" />
    <TslModal />
    <SyncTemplateModal @success="handleRefresh" />

    <Grid table-title="物模型列表">
      <template #toolbar-tools>
        <TableAction
          :actions="[
            {
              label: $t('ui.actionTitle.create', ['物模型']),
              type: 'primary',
              icon: ACTION_ICON.ADD,
              auth: ['iot:thing-model:create'],
              onClick: handleCreate,
            },
            {
              label: '同步物模型',
              type: 'primary',
              auth: ['iot:thing-model:create'],
              ifShow: isThirdParty,
              onClick: handleOpenSyncTemplate,
            },
            {
              label: '同步云帆物模型',
              type: 'primary',
              auth: ['iot:thing-model:create'],
              ifShow: isYunfan,
              onClick: handleSyncYunfanModel,
            },
            {
              label: 'TSL',
              type: 'primary',
              auth: ['iot:thing-model:query'],
              onClick: handleOpenTsl,
            },
          ]"
        />
      </template>
      <template #dataDefinition="{ row }">
        <DataDefinition :data="row" />
      </template>
      <template #actions="{ row }">
        <TableAction
          :actions="[
            {
              label: $t('common.edit'),
              type: 'link',
              icon: ACTION_ICON.EDIT,
              auth: ['iot:thing-model:update'],
              onClick: handleEdit.bind(null, row),
            },
            {
              label: $t('common.delete'),
              type: 'link',
              danger: true,
              icon: ACTION_ICON.DELETE,
              auth: ['iot:thing-model:delete'],
              popConfirm: {
                title: $t('ui.actionMessage.deleteConfirm', [row.name]),
                confirm: handleDelete.bind(null, row),
              },
            },
          ]"
        />
      </template>
    </Grid>
  </div>
</template>
