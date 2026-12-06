<script lang="ts" setup>
import { useVbenModal } from '@vben/common-ui';

import { message } from 'antdv-next';

import { useVbenForm } from '#/adapter/form';
import { updateOtaDeviceFirmware } from '#/api/iot/ota/device';
import { getOtaFirmwarePage } from '#/api/iot/ota/firmware';
import { $t } from '#/locales';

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
      component: 'Input',
      fieldName: 'deviceId',
      dependencies: {
        triggerFields: [''],
        show: () => false,
      },
    },
    {
      fieldName: 'firmwareId',
      label: '当前固件',
      component: 'Select',
      componentProps: {
        placeholder: '请选择设备当前固件',
      },
      rules: 'required',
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
      // 提交登记（同值幂等；升级中/产品不匹配由后端校验）
      const data = (await formApi.getValues()) as {
        deviceId: number;
        firmwareId: number;
      };
      await updateOtaDeviceFirmware(data);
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
      productId: number;
      currentFirmwareId?: number;
    };
    if (!data?.deviceId || !data?.productId) {
      return;
    }
    modalApi.lock();
    try {
      // 加载产品下的固件列表，作为登记选项
      const result = await getOtaFirmwarePage({
        pageNo: 1,
        pageSize: 100,
        productId: data.productId,
      });
      await formApi.setValues({
        deviceId: data.deviceId,
        firmwareId: data.currentFirmwareId,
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
  <Modal class="w-2/5" title="登记设备当前固件">
    <Form class="mx-4" />
  </Modal>
</template>
