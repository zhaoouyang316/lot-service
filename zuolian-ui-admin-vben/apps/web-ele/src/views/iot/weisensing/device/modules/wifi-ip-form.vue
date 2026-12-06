<script lang="ts" setup>
import type { IotWeisensingApi } from '#/api/iot/weisensing';

import { ref } from 'vue';

import { useVbenModal } from '@vben/common-ui';

import { ElMessage } from 'element-plus';

import { useVbenForm } from '#/adapter/form';
import { configWeisensingWifiIp } from '#/api/iot/weisensing';

const emit = defineEmits(['success']);

/** 当前设备（modal data 传入） */
const device = ref<IotWeisensingApi.Device>();

const [Form, formApi] = useVbenForm({
  commonConfig: {
    componentProps: {
      class: 'w-full',
    },
    formItemClass: 'col-span-2',
    labelWidth: 100,
  },
  layout: 'horizontal',
  schema: [
    {
      fieldName: 'mode',
      label: 'IP 模式',
      component: 'RadioGroup',
      componentProps: {
        options: [
          { label: 'DHCP（自动获取）', value: 0 },
          { label: '静态 IP', value: 1 },
        ],
      },
      rules: 'required',
      help: '静态 IP 的具体地址由设备本地配置，此命令仅切换模式',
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
    const data = await formApi.getValues();
    try {
      const id = await configWeisensingWifiIp({
        deviceId: device.value!.id!,
        mode: data.mode as number,
      });
      await modalApi.close();
      emit('success', id);
      ElMessage.info(
        `IP 模式设置已下发（日志 #${id}），结果见「命令日志」页签`,
      );
    } finally {
      modalApi.unlock();
    }
  },
  onOpenChange(isOpen: boolean) {
    if (isOpen) {
      formApi.resetForm();
      device.value = modalApi.getData() as IotWeisensingApi.Device;
    }
  },
});
</script>

<template>
  <Modal
    :title="`设置 WiFi IP 模式（0x7C）- ${device?.deviceName ?? ''}`"
    class="w-1/3"
  >
    <Form class="mx-4" />
  </Modal>
</template>
