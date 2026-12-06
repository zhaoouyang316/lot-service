<script lang="ts" setup>
import type { IotWeisensingApi } from '#/api/iot/weisensing';

import { ref } from 'vue';

import { useVbenModal } from '@vben/common-ui';

import { ElMessage } from 'element-plus';

import { useVbenForm, z } from '#/adapter/form';
import { configWeisensingWifi } from '#/api/iot/weisensing';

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
      fieldName: 'ssid',
      label: 'WiFi SSID',
      component: 'Input',
      componentProps: {
        placeholder: '设备将重连的热点名称',
        maxlength: 32,
      },
      rules: z.string().min(1, 'SSID 不能为空').max(32, 'SSID 不超过 32 字符'),
    },
    {
      fieldName: 'password',
      label: 'WiFi 密码',
      component: 'Input',
      componentProps: {
        placeholder: '热点密码',
        type: 'password',
        maxlength: 64,
      },
      rules: z.string().min(1, '密码不能为空').max(64, '密码不超过 64 字符'),
      help: '下发后设备断开重连新热点，期间短暂离线属正常',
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
      const id = await configWeisensingWifi({
        deviceId: device.value!.id!,
        ssid: data.ssid as string,
        password: data.password as string,
      });
      await modalApi.close();
      emit('success', id);
      ElMessage.info(`改配 WiFi 已下发（日志 #${id}），结果见「命令日志」页签`);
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
    :title="`改配 WiFi（0x6B）- ${device?.deviceName ?? ''}`"
    class="w-1/3"
  >
    <Form class="mx-4" />
  </Modal>
</template>
