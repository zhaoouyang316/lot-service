<script lang="ts" setup>
import { ref } from 'vue';

import { useVbenModal } from '@vben/common-ui';

import { ElMessage } from 'element-plus';

import { useVbenForm } from '#/adapter/form';
import { setYunfanProperties } from '#/api/iot/yunfan';

import { useSetFormSchema, WRITABLE_PROPERTIES } from '../data';

/**
 * 设置设备属性弹窗（下行 set）。
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone。
 * 仅 rw 属性可写；留空字段不下发（提交时过滤），值域由后端 YunfanCommandService 按模板强校验。
 * 下发返回命令主键，由维护页轮询终态。
 */
const emit = defineEmits(['success']);

const deviceId = ref<number>();

const [Form, formApi] = useVbenForm({
  commonConfig: {
    componentProps: { class: 'w-full' },
    formItemClass: 'col-span-2',
    labelWidth: 140,
  },
  layout: 'horizontal',
  schema: useSetFormSchema(),
  showDefaultActions: false,
});

const [Modal, modalApi] = useVbenModal({
  async onConfirm() {
    const { valid } = await formApi.validate();
    if (!valid) {
      return;
    }
    const data = await formApi.getValues();
    // 仅收集非空字段（留空表示不下发该属性）
    const params: Record<string, any> = {};
    for (const prop of WRITABLE_PROPERTIES) {
      const v = data[prop.identifier];
      if (v !== undefined && v !== null && v !== '') {
        params[prop.identifier] = v;
      }
    }
    if (Object.keys(params).length === 0) {
      ElMessage.warning('请至少填写一个要修改的属性');
      return;
    }
    modalApi.lock();
    try {
      const id = await setYunfanProperties({
        deviceId: deviceId.value!,
        params,
      });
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
  },
});
</script>

<template>
  <Modal title="设置设备属性（下行 set）" class="w-1/2">
    <div class="mx-4 mb-2 text-xs text-gray-500">
      仅填写需要修改的属性，留空表示不下发；值域由后端按模板强校验，设备须在线方可应答。
    </div>
    <Form class="mx-4" />
  </Modal>
</template>
