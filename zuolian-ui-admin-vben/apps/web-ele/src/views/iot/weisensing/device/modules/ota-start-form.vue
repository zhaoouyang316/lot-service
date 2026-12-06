<script lang="ts" setup>
import { ref } from 'vue';

import { useVbenModal } from '@vben/common-ui';

import { ElMessage, ElOption, ElSelect } from 'element-plus';

import {
  getWeisensingDevicePage,
  getWeisensingFirmwarePage,
  startWeisensingOta,
} from '#/api/iot/weisensing';

const emit = defineEmits(['success']);

const deviceOptions = ref<{ label: string; value: number }[]>([]);
const firmwareOptions = ref<{ label: string; value: number }[]>([]);
const selectedDeviceIds = ref<number[]>([]);
const selectedFirmwareId = ref<number>();

const [Modal, modalApi] = useVbenModal({
  async onConfirm() {
    if (selectedDeviceIds.value.length === 0) {
      ElMessage.warning('请选择要升级的设备');
      return;
    }
    if (!selectedFirmwareId.value) {
      ElMessage.warning('请选择固件');
      return;
    }
    modalApi.lock();
    try {
      const results = await startWeisensingOta({
        deviceIds: selectedDeviceIds.value,
        firmwareId: selectedFirmwareId.value,
      });
      await modalApi.close();
      emit('success');
      // 逐台独立成败：逐台提示发起结果（进度看「OTA 升级」页签）
      const ok = results.filter((r) => r.success).length;
      for (const r of results) {
        if (r.success) {
          ElMessage.success(
            `设备 #${r.deviceId} 已发起（会话 #${r.sessionId}）`,
          );
        } else {
          ElMessage.error(`设备 #${r.deviceId} 发起失败：${r.errorMessage}`);
        }
      }
      if (results.length > 1) {
        ElMessage.info(`共 ${ok}/${results.length} 台发起成功`);
      }
    } finally {
      modalApi.unlock();
    }
  },
  async onOpenChange(isOpen: boolean) {
    if (!isOpen) {
      return;
    }
    // 预选当前设备（维护区进入时传入 deviceId）
    const preset = modalApi.getData() as number | undefined;
    selectedDeviceIds.value = preset ? [preset] : [];
    selectedFirmwareId.value = undefined;
    modalApi.lock();
    try {
      // 设备选项（维森设备全量，第一页 100 条）
      const [devicePage, firmwarePage] = await Promise.all([
        getWeisensingDevicePage({ pageNo: 1, pageSize: 100 }),
        getWeisensingFirmwarePage({
          pageNo: 1,
          pageSize: 100,
          status: 'ENABLED',
        }),
      ]);
      deviceOptions.value = (devicePage.list || []).map((d) => ({
        label: d.deviceName
          ? `${d.deviceName}（SC ${d.scCode ?? '-'}）`
          : `#${d.id}`,
        value: d.id!,
      }));
      firmwareOptions.value = (firmwarePage.list || []).map((f) => ({
        label: f.versionText
          ? `${f.versionText}（原始值 ${f.versionRaw}，${f.packNum ?? '?'} 包）`
          : `#${f.id}`,
        value: f.id!,
      }));
      if (firmwareOptions.value.length === 0) {
        ElMessage.warning('暂无启用的固件，请先在「固件库」页签上传');
      }
    } finally {
      modalApi.unlock();
    }
  },
});
</script>

<template>
  <Modal title="发起 OTA 升级（0x66 分包传输）" class="w-2/5">
    <div class="flex flex-col gap-4 py-2">
      <div>
        <div class="mb-2 text-13px font-medium">升级设备（可多选）</div>
        <ElSelect
          v-model="selectedDeviceIds"
          multiple
          filterable
          placeholder="选择要升级的设备"
          clearable
          class="w-full"
        >
          <ElOption
            v-for="opt in deviceOptions"
            :key="opt.value"
            :label="opt.label"
            :value="opt.value"
          />
        </ElSelect>
      </div>
      <div>
        <div class="mb-2 text-13px font-medium">目标固件</div>
        <ElSelect
          v-model="selectedFirmwareId"
          placeholder="选择固件（仅显示启用状态）"
          clearable
          class="w-full"
        >
          <ElOption
            v-for="opt in firmwareOptions"
            :key="opt.value"
            :label="opt.label"
            :value="opt.value"
          />
        </ElSelect>
      </div>
      <div class="text-13px text-gray-500">
        逐台独立成败：离线设备登记 PENDING
        待上线后传输；升级期间互斥命令（改配/重启等）将被拦截
      </div>
    </div>
  </Modal>
</template>
