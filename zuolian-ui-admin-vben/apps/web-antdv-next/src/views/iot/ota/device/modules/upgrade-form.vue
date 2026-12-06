<script lang="ts" setup>
import { useVbenModal } from '@vben/common-ui';
import { IoTOtaTaskDeviceScopeEnum } from '@vben/constants';

import { message } from 'antdv-next';

import { useVbenForm } from '#/adapter/form';
import { getOtaFirmwarePage } from '#/api/iot/ota/firmware';
import { createOtaTask } from '#/api/iot/ota/task';
import { $t } from '#/locales';

import { IoTOtaTaskStrategyOptions } from '../../task/data';

const emit = defineEmits(['success']);

const [Form, formApi] = useVbenForm({
  commonConfig: {
    componentProps: {
      class: 'w-full',
    },
    formItemClass: 'col-span-2',
    labelWidth: 80,
  },
  layout: 'horizontal',
  schema: [
    {
      fieldName: 'name',
      label: '任务名称',
      component: 'Input',
      componentProps: {
        placeholder: '请输入任务名称',
      },
      rules: 'required',
    },
    {
      fieldName: 'firmwareId',
      label: '目标固件',
      component: 'Select',
      componentProps: {
        placeholder: '请选择目标固件',
      },
      rules: 'required',
    },
    {
      fieldName: 'strategy',
      label: '更新策略',
      component: 'Select',
      componentProps: {
        options: IoTOtaTaskStrategyOptions,
        placeholder: '请选择更新策略',
      },
      defaultValue: 0,
    },
    {
      fieldName: 'description',
      label: '任务描述',
      component: 'TextArea',
      componentProps: {
        placeholder: '请输入任务描述',
        rows: 3,
      },
    },
  ],
  showDefaultActions: false,
});

const [Modal, modalApi] = useVbenModal({
  async onConfirm() {
    const { valid } = await formApi.validate();
    if (!valid) {
      return;
    }
    modalApi.lock();
    try {
      // 组装单设备升级任务并提交（在线设备即时推送，离线由定时任务兜底）
      const data = modalApi.getData() as { deviceId: number };
      const values = (await formApi.getValues()) as {
        name: string;
        firmwareId: number;
        strategy?: number;
        description?: string;
      };
      await createOtaTask({
        name: values.name,
        description: values.description,
        firmwareId: values.firmwareId,
        deviceScope: IoTOtaTaskDeviceScopeEnum.SELECT.value,
        deviceIds: [data.deviceId],
        strategy: values.strategy ?? 0,
      });
      // 关闭并提示
      await modalApi.close();
      emit('success');
      message.success($t('ui.actionMessage.operationSuccess'));
    } finally {
      modalApi.unlock();
    }
  },
  async onOpenChange(isOpen: boolean) {
    if (!isOpen) {
      return;
    }
    // 加载数据
    const data = modalApi.getData() as {
      deviceId: number;
      deviceName?: string;
      productId: number;
      latestFirmwareId?: number;
      latestFirmwareVersion?: string;
    };
    if (!data?.deviceId || !data?.productId) {
      return;
    }
    modalApi.lock();
    try {
      // 加载产品下的固件列表，默认选中最新固件
      const result = await getOtaFirmwarePage({
        pageNo: 1,
        pageSize: 100,
        productId: data.productId,
      });
      await formApi.setValues({
        name: `manual-${data.deviceName}-${Date.now()}`,
        firmwareId: data.latestFirmwareId,
        strategy: 0,
      });
      formApi.updateSchema([
        {
          fieldName: 'firmwareId',
          componentProps: {
            options: (result.list || []).map((firmware) => ({
              label: firmware.name
                ? `${firmware.name}（${firmware.version}）`
                : firmware.version,
              value: firmware.id,
            })),
          },
        },
      ]);
    } finally {
      modalApi.unlock();
    }
  },
});
</script>

<template>
  <Modal class="w-2/5" title="发起设备升级">
    <Form class="mx-4" />
  </Modal>
</template>
