<script lang="ts" setup>
import type { UploadFile } from 'element-plus';

import { ref } from 'vue';

import { useVbenModal } from '@vben/common-ui';

import {
  ElButton,
  ElInput,
  ElInputNumber,
  ElMessage,
  ElUpload,
} from 'element-plus';

import { uploadWeisensingFirmware } from '#/api/iot/weisensing';

const emit = defineEmits(['success']);

/** 选中的固件文件（auto-upload 关闭，on-change 暂存 raw） */
const fileRef = ref<File>();
const versionRaw = ref<number>();
const packSize = ref<number>();
const remark = ref('');

/** ElUpload on-change：拦截自动上传，仅暂存原始文件 */
function handleChange(uploadFile: UploadFile) {
  fileRef.value = uploadFile.raw;
}

function handleRemove() {
  fileRef.value = undefined;
}

const [Modal, modalApi] = useVbenModal({
  async onConfirm() {
    if (!fileRef.value) {
      ElMessage.warning('请选择固件 bin 文件');
      return;
    }
    if (!versionRaw.value) {
      ElMessage.warning('请填写协议版本原始值（VERIFIED 比对用）');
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
      ElMessage.success(`固件已登记（#${id}），sha256/包数已自动计算`);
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
        <ElUpload
          :auto-upload="false"
          :limit="1"
          accept=".bin"
          :on-change="handleChange"
          :on-remove="handleRemove"
        >
          <ElButton>选择文件（.bin）</ElButton>
        </ElUpload>
      </div>
      <div class="flex items-center gap-2">
        <span class="w-28 text-right">版本原始值</span>
        <ElInputNumber
          v-model="versionRaw"
          :min="1"
          :max="65535"
          placeholder="例如 9827"
          class="!w-full"
        />
      </div>
      <div class="flex items-center gap-2">
        <span class="w-28 text-right">每包字节数</span>
        <ElInputNumber
          v-model="packSize"
          :min="1"
          :max="65535"
          placeholder="留空默认 2019（厂商实测值）"
          class="!w-full"
        />
      </div>
      <div class="flex items-center gap-2">
        <span class="w-28 text-right">备注</span>
        <ElInput v-model="remark" placeholder="例如：厂商 2026-11 出厂版" />
      </div>
      <div class="text-13px text-gray-500">
        上传后自动计算 SHA-256 与总包数；sha256 请与厂商交付清单人工比对
      </div>
    </div>
  </Modal>
</template>
