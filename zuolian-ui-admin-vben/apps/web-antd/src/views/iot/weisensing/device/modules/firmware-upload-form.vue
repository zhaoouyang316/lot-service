<script lang="ts" setup>
import { ref } from 'vue';

import { useVbenModal } from '@vben/common-ui';

import { Button, Input, InputNumber, message, Upload } from 'ant-design-vue';

import { uploadWeisensingFirmware } from '#/api/iot/weisensing';

const emit = defineEmits(['success']);

/** 选中的固件文件（beforeUpload 拦截，不自动上传） */
const fileRef = ref<File>();
const versionRaw = ref<number>();
const packSize = ref<number>();
const remark = ref('');

/** 拦截 antd Upload 自动上传，仅暂存文件 */
function handleBeforeUpload(file: File) {
  fileRef.value = file;
  return false;
}

function handleRemove() {
  fileRef.value = undefined;
}

const [Modal, modalApi] = useVbenModal({
  async onConfirm() {
    if (!fileRef.value) {
      message.warning('请选择固件 bin 文件');
      return;
    }
    if (!versionRaw.value) {
      message.warning('请填写协议版本原始值（VERIFIED 比对用）');
      return;
    }
    modalApi.lock();
    try {
      const formData = new FormData();
      formData.append('file', fileRef.value);
      formData.append('versionRaw', String(versionRaw.value));
      if (packSize.value) {
        formData.append('packSize', String(packSize.value));
      }
      if (remark.value) {
        formData.append('remark', remark.value);
      }
      const id = await uploadWeisensingFirmware(formData);
      await modalApi.close();
      emit('success');
      message.success(`固件已登记（#${id}），sha256/包数已自动计算`);
    } finally {
      modalApi.unlock();
    }
  },
  onOpenChange(isOpen: boolean) {
    if (isOpen) {
      fileRef.value = undefined;
      versionRaw.value = undefined;
      packSize.value = undefined;
      remark.value = '';
    }
  },
});
</script>

<template>
  <Modal title="上传维森固件" class="w-2/5">
    <div class="flex flex-col gap-4 py-2">
      <div>
        <div class="mb-2 text-13px font-medium">固件 bin 文件</div>
        <Upload
          :max-count="1"
          accept=".bin"
          :before-upload="handleBeforeUpload"
          @remove="handleRemove"
        >
          <Button>选择文件（.bin）</Button>
        </Upload>
      </div>
      <div class="flex items-center gap-2">
        <span class="w-28 text-right">版本原始值</span>
        <InputNumber
          v-model:value="versionRaw"
          :min="1"
          :max="65535"
          placeholder="例如 9827"
          class="!w-full"
        />
      </div>
      <div class="flex items-center gap-2">
        <span class="w-28 text-right">每包字节数</span>
        <InputNumber
          v-model:value="packSize"
          :min="1"
          :max="65535"
          placeholder="留空默认 2019（厂商实测值）"
          class="!w-full"
        />
      </div>
      <div class="flex items-center gap-2">
        <span class="w-28 text-right">备注</span>
        <Input v-model:value="remark" placeholder="例如：厂商 2026-11 出厂版" />
      </div>
      <div class="text-13px text-gray-500">
        上传后自动计算 SHA-256 与总包数；sha256 请与厂商交付清单人工比对
      </div>
    </div>
  </Modal>
</template>
