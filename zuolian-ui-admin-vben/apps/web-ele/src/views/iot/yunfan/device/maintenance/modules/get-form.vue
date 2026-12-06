<script lang="ts" setup>
import { ref } from 'vue';

import { useVbenModal } from '@vben/common-ui';

import { ElMessage } from 'element-plus';

import { useVbenForm } from '#/adapter/form';
import { getYunfanProperties } from '#/api/iot/yunfan';

import { ALL_READABLE_KEYS, GET_KEY_OPTIONS } from '../data';

/**
 * 读取设备属性弹窗（下行 get）。
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone。
 * 键须为模板可读属性（后端 READABLE 强校验）；下发返回命令主键，由维护页轮询终态并解析响应快照。
 */
const emit = defineEmits(['success']);

const deviceId = ref<number>();

const [Form, formApi] = useVbenForm({
  commonConfig: {
    componentProps: { class: 'w-full' },
    formItemClass: 'col-span-2',
    labelWidth: 80,
  },
  layout: 'horizontal',
  schema: [
    {
      fieldName: 'keys',
      label: '读取属性',
      component: 'Select',
      componentProps: {
        mode: 'multiple',
        options: GET_KEY_OPTIONS,
        placeholder: '选择要读取的属性（默认全部）',
        allowClear: true,
        maxTagCount: 'responsive',
      },
      rules: 'selectRequired',
      help: '默认读取全部属性；设备须在线方可应答，离线将超时',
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
    const data = await formApi.getValues();
    const keys = (data.keys as string[]) ?? [];
    if (keys.length === 0) {
      ElMessage.warning('请至少选择一个属性');
      return;
    }
    modalApi.lock();
    try {
      const id = await getYunfanProperties({ deviceId: deviceId.value!, keys });
      await modalApi.close();
      emit('success', id);
    } finally {
      modalApi.unlock();
    }
  },
  async onOpenChange(isOpen: boolean) {
    if (!isOpen) {
      return;
    }
    deviceId.value = modalApi.getData() as number;
    await formApi.resetForm();
    await formApi.setValues({ keys: ALL_READABLE_KEYS });
  },
});
</script>

<template>
  <Modal title="读取设备属性（下行 get）" class="w-1/2">
    <Form class="mx-4" />
  </Modal>
</template>
