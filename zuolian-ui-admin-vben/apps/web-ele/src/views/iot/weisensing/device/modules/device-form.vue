<script lang="ts" setup>
import type { IotWeisensingApi } from '#/api/iot/weisensing';

import { ref } from 'vue';

import { useVbenModal } from '@vben/common-ui';

import { ElMessage } from 'element-plus';

import { useVbenForm, z } from '#/adapter/form';
import {
  createWeisensingDevice,
  updateWeisensingDevice,
} from '#/api/iot/weisensing';

import { useDeviceFormSchema } from '../data';

const emit = defineEmits(['success']);

/** 编辑态设备（null=录入） */
const editDevice = ref<IotWeisensingApi.Device>();

/** 编辑态 schema：只开放备注昵称/序列号（SC/产品/名称为身份字段不可改） */
function useEditSchema() {
  return [
    {
      fieldName: 'deviceName',
      label: '设备名称',
      component: 'Input',
      componentProps: { disabled: true },
      help: '身份字段不可修改',
    },
    {
      fieldName: 'nickname',
      label: '备注昵称',
      component: 'Input',
      componentProps: { placeholder: '例如：302 房间', maxlength: 64 },
      rules: z.string().max(64, '备注昵称不能超过 64 个字符').optional(),
    },
    {
      fieldName: 'serialNumber',
      label: '设备序列号',
      component: 'Input',
      componentProps: { placeholder: '机身序列号（可选）', maxlength: 64 },
      rules: z.string().max(64, '序列号不能超过 64 个字符').optional(),
    },
  ];
}

const [Form, formApi] = useVbenForm({
  commonConfig: {
    componentProps: {
      class: 'w-full',
    },
    formItemClass: 'col-span-2',
    labelWidth: 100,
  },
  layout: 'horizontal',
  schema: useDeviceFormSchema(),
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
      if (editDevice.value?.id) {
        // 编辑：只提交可变字段
        await updateWeisensingDevice({
          id: editDevice.value.id,
          nickname: (data.nickname as string) || undefined,
          serialNumber: (data.serialNumber as string) || undefined,
        });
        ElMessage.success('设备已更新');
      } else {
        const id = await createWeisensingDevice({
          sc: data.sc as string,
          deviceName: data.deviceName as string,
          productId: data.productId as number,
          nickname: (data.nickname as string) || undefined,
        });
        ElMessage.success(`录入成功（设备 #${id}），设备上电即自动识别`);
      }
      await modalApi.close();
      emit('success');
    } finally {
      modalApi.unlock();
    }
  },
  async onOpenChange(isOpen: boolean) {
    if (!isOpen) {
      editDevice.value = undefined;
      return;
    }
    const row = modalApi.getData() as IotWeisensingApi.Device | undefined;
    // 编辑态：切换为编辑 schema 并回填；录入态：完整录入 schema
    await formApi.resetForm();
    await formApi.updateSchema(
      row?.id ? (useEditSchema() as never) : (useDeviceFormSchema() as never),
    );
    if (row?.id) {
      editDevice.value = row;
      await formApi.setValues({
        deviceName: row.deviceName,
        nickname: row.nickname,
        serialNumber: row.serialNumber,
      });
    }
  },
});
</script>

<template>
  <Modal :title="editDevice ? '编辑维森设备' : '录入维森设备'" class="w-1/3">
    <Form class="mx-4" />
  </Modal>
</template>
