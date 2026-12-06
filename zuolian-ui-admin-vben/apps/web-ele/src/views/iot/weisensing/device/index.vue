<script lang="ts" setup>
import type { ComponentPublicInstance } from 'vue';

import type { PageParam } from '@vben/request';

import type { VxeTableGridOptions } from '#/adapter/vxe-table';
import type { IotWeisensingApi } from '#/api/iot/weisensing';

import { computed, nextTick, onMounted, onUnmounted, ref } from 'vue';
import { useRoute } from 'vue-router';

import { Page, useVbenModal } from '@vben/common-ui';
import { parseId } from '@vben/utils';

import {
  ElButton,
  ElCard,
  ElDescriptions,
  ElDescriptionsItem,
  ElDialog,
  ElInput,
  ElInputNumber,
  ElLoading,
  ElMessage,
  ElMessageBox,
  ElTabPane,
  ElTabs,
  ElTag,
} from 'element-plus';

import { TableAction, useVbenVxeGrid } from '#/adapter/vxe-table';
import {
  cancelWeisensingOta,
  configWeisensingServer,
  deleteWeisensingDevice,
  deleteWeisensingFirmware,
  getWeisensingAlarmPage,
  getWeisensingCommandPage,
  getWeisensingDevice,
  getWeisensingDevicePage,
  getWeisensingFirmwarePage,
  getWeisensingOtaSessionPage,
  handleWeisensingAlarm,
  queryWeisensingBedState,
  queryWeisensingDeviceInfo,
  queryWeisensingDeviceState,
  rebootWeisensingDevice,
  syncWeisensingTime,
  updateWeisensingFirmware,
} from '#/api/iot/weisensing';
import { $t } from '#/locales';

import {
  useAlarmGridColumns,
  useCommandGridColumns,
  useFirmwareGridColumns,
  useGridColumns,
  useGridFormSchema,
  useOtaGridColumns,
} from './data';
import DeviceForm from './modules/device-form.vue';
import FirmwareUploadForm from './modules/firmware-upload-form.vue';
import OtaStartForm from './modules/ota-start-form.vue';
import WifiForm from './modules/wifi-form.vue';
import WifiIpForm from './modules/wifi-ip-form.vue';

const route = useRoute();

/** 当前选中设备（下方信息卡/告警/命令针对它展示） */
const selectedDevice = ref<IotWeisensingApi.Device>();

const [DeviceFormModal, deviceFormModalApi] = useVbenModal({
  connectedComponent: DeviceForm,
  destroyOnClose: true,
});

const [WifiFormModal, wifiFormModalApi] = useVbenModal({
  connectedComponent: WifiForm,
  destroyOnClose: true,
});

const [WifiIpFormModal, wifiIpFormModalApi] = useVbenModal({
  connectedComponent: WifiIpForm,
  destroyOnClose: true,
});

const [FirmwareUploadFormModal, firmwareUploadFormModalApi] = useVbenModal({
  connectedComponent: FirmwareUploadForm,
  destroyOnClose: true,
});

const [OtaStartFormModal, otaStartFormModalApi] = useVbenModal({
  connectedComponent: OtaStartForm,
  destroyOnClose: true,
});

/** 命令下发的自动轮询定时器（下发后刷命令日志直至终态/超时） */
let commandPollTimer: ReturnType<typeof setTimeout> | undefined;

/** [IOT-DEPLOY] 选中设备在线状态轮询：selectedDevice 为进入/选中时快照，设备 TCP 断连/重连后
 * 若不刷新则命令按钮持续禁用（用户视角「不能操作」）；每 10s 重查，状态变化才替换并同步刷列表 */
let onlinePollTimer: ReturnType<typeof setInterval> | undefined;

onUnmounted(() => {
  if (commandPollTimer) {
    clearTimeout(commandPollTimer);
  }
  if (onlinePollTimer) {
    clearInterval(onlinePollTimer);
  }
});

/** 重查选中设备：TCP 断连/重连后在线状态与命令按钮解禁自动跟随。 */
async function refreshSelectedOnline() {
  if (!selectedDevice.value?.id) {
    return;
  }
  try {
    const fresh = await getWeisensingDevice(selectedDevice.value.id);
    if (fresh && fresh.online !== selectedDevice.value.online) {
      const wasOffline = !selectedDevice.value.online;
      selectedDevice.value = fresh;
      gridApi.query();
      ElMessage.info(
        `「${fresh.deviceName}」${wasOffline ? '已上线' : '已离线'}`,
      );
    }
  } catch {
    // 忽略单次轮询失败（如后端重启中），下个周期重试
  }
}

/** 命令下发后的轮询：每 3s 刷命令日志，最多 30s（终态靠后端 5s 超时/应答更新） */
function scheduleCommandPoll() {
  if (commandPollTimer) {
    clearTimeout(commandPollTimer);
  }
  let elapsed = 0;
  const tick = () => {
    elapsed += 3000;
    commandGridApi.query();
    if (elapsed < 30_000) {
      commandPollTimer = setTimeout(tick, 3000);
    }
  };
  commandPollTimer = setTimeout(tick, 3000);
}

// ---------- 设备列表 ----------

const [Grid, gridApi] = useVbenVxeGrid({
  formOptions: {
    schema: useGridFormSchema(),
  },
  gridOptions: {
    columns: useGridColumns(),
    height: 'auto',
    keepSource: true,
    pagerConfig: {
      pageSize: 10,
    },
    proxyConfig: {
      ajax: {
        query: async (
          {
            page,
          }: {
            page: { currentPage: number; pageSize: number };
          },
          formValues,
        ) => {
          return await getWeisensingDevicePage({
            pageNo: page.currentPage,
            pageSize: page.pageSize,
            ...formValues,
          } as PageParam);
        },
      },
    },
    rowConfig: {
      keyField: 'id',
      isHover: true,
    },
    toolbarConfig: {
      refresh: true,
    },
  } as VxeTableGridOptions<IotWeisensingApi.Device>,
});

/** 选中设备（展示详情区） */
function handleSelect(row: IotWeisensingApi.Device) {
  selectedDevice.value = row;
}

/** 维护区卡片实例（「维护」按钮 / 跳转自动选中后滚动定位） */
const maintenanceCardRef = ref<ComponentPublicInstance>();

/** 滚动定位到维护区：列表 Grid 占满首屏，维护区渲染在视口外，不滚动则看不到操作按钮 */
function scrollIntoMaintenance() {
  nextTick(() => {
    maintenanceCardRef.value?.$el?.scrollIntoView({
      behavior: 'smooth',
      block: 'start',
    });
  });
}

/** 操作列「维护」：选中设备并滚动到下方维护区（命令按钮/改配弹窗/OTA 都在其中） */
function handleMaintain(row: IotWeisensingApi.Device) {
  selectedDevice.value = row;
  scrollIntoMaintenance();
}

/** 删除设备 */
async function handleDelete(row: IotWeisensingApi.Device) {
  const loadingInstance = ElLoading.service({
    text: $t('ui.actionMessage.deleting', [row.deviceName]),
  });
  try {
    await deleteWeisensingDevice(row.id!);
    ElMessage.success($t('ui.actionMessage.deleteSuccess', [row.deviceName]));
    if (selectedDevice.value?.id === row.id) {
      selectedDevice.value = undefined;
    }
    gridApi.query();
  } finally {
    loadingInstance.close();
  }
}

/** 命令下发后的通用提示（返回命令日志编号，结果自动轮询命令日志页签） */
function commandIssued(id: number, name: string) {
  ElMessage.info(
    `「${name}」已下发（日志 #${id}），结果自动刷新「命令日志」页签`,
  );
  commandGridApi.query();
  scheduleCommandPoll();
}

// ---------- 命令操作 ----------

async function handleSyncTime() {
  const id = await syncWeisensingTime(selectedDevice.value!.id!);
  commandIssued(id, '时间同步');
}

async function handleQueryInfo() {
  const id = await queryWeisensingDeviceInfo(selectedDevice.value!.id!);
  commandIssued(id, '查询设备信息');
}

async function handleQueryState() {
  const id = await queryWeisensingDeviceState(selectedDevice.value!.id!);
  commandIssued(id, '查询设备状态');
}

async function handleQueryBedState() {
  const id = await queryWeisensingBedState(selectedDevice.value!.id!);
  commandIssued(id, '查询在离床');
}

async function handleReboot() {
  const id = await rebootWeisensingDevice(selectedDevice.value!.id!);
  commandIssued(id, '远程重启');
}

function openWifiForm() {
  wifiFormModalApi.setData(selectedDevice.value).open();
}

function openWifiIpForm() {
  wifiIpFormModalApi.setData(selectedDevice.value).open();
}

function openOtaStart() {
  otaStartFormModalApi.setData(selectedDevice.value?.id).open();
}

/** 设备编辑（身份字段不可改） */
function handleEditDevice(row: IotWeisensingApi.Device) {
  deviceFormModalApi.setData(row).open();
}

// ---------- 0x6A 改配弹窗 ----------

const configOpen = ref(false);
const configForm = ref<{ host: string; port: number }>({
  host: '',
  port: 48_092,
});

function openConfig() {
  const device = selectedDevice.value!;
  // 预填当前回显值（若无则留空，由运维填写新指向）
  configForm.value = {
    host: device.serverAddress || '',
    port: device.serverPort || 48_092,
  };
  configOpen.value = true;
}

async function handleConfigConfirm() {
  if (!configForm.value.host) {
    ElMessage.warning('请填写服务器地址');
    return;
  }
  const id = await configWeisensingServer({
    deviceId: selectedDevice.value!.id!,
    host: configForm.value.host,
    port: configForm.value.port,
  });
  configOpen.value = false;
  commandIssued(id, '改配服务器');
}

// ---------- 告警记录 ----------
const [AlarmGrid, alarmGridApi] = useVbenVxeGrid({
  gridOptions: {
    columns: useAlarmGridColumns(),
    height: 300,
    keepSource: true,
    pagerConfig: {
      pageSize: 5,
    },
    proxyConfig: {
      ajax: {
        query: async ({
          page,
        }: {
          page: { currentPage: number; pageSize: number };
        }) => {
          return await getWeisensingAlarmPage({
            pageNo: page.currentPage,
            pageSize: page.pageSize,
            deviceId: selectedDevice.value?.id,
          } as PageParam);
        },
      },
    },
    rowConfig: {
      keyField: 'id',
      isHover: true,
    },
    toolbarConfig: {
      refresh: true,
    },
  } as VxeTableGridOptions<IotWeisensingApi.AlarmRecord>,
});

/** 处理告警（eslint no-alert：ElMessageBox.prompt 替代 window.prompt，取消时中止） */
async function handleAlarmProcess(row: IotWeisensingApi.AlarmRecord) {
  const result = await ElMessageBox.prompt('处理备注（可留空）', '处理告警', {
    confirmButtonText: '确定',
    cancelButtonText: '取消',
    inputValue: '',
  }).catch(() => null);
  if (!result) return;
  await handleWeisensingAlarm(row.id!, result.value || undefined);
  ElMessage.success('告警已处理');
  alarmGridApi.query();
}

// ---------- 命令日志 ----------

const [CommandGrid, commandGridApi] = useVbenVxeGrid({
  gridOptions: {
    columns: useCommandGridColumns(),
    height: 300,
    keepSource: true,
    pagerConfig: {
      pageSize: 5,
    },
    proxyConfig: {
      ajax: {
        query: async ({
          page,
        }: {
          page: { currentPage: number; pageSize: number };
        }) => {
          return await getWeisensingCommandPage({
            pageNo: page.currentPage,
            pageSize: page.pageSize,
            deviceId: selectedDevice.value?.id,
          } as PageParam);
        },
      },
    },
    rowConfig: {
      keyField: 'id',
      isHover: true,
    },
    toolbarConfig: {
      refresh: true,
    },
  } as VxeTableGridOptions<IotWeisensingApi.CommandLog>,
});

// ---------- 固件库 ----------

const [FirmwareGrid, firmwareGridApi] = useVbenVxeGrid({
  gridOptions: {
    columns: useFirmwareGridColumns(),
    height: 300,
    keepSource: true,
    pagerConfig: {
      pageSize: 5,
    },
    proxyConfig: {
      ajax: {
        query: async ({
          page,
        }: {
          page: { currentPage: number; pageSize: number };
        }) => {
          return await getWeisensingFirmwarePage({
            pageNo: page.currentPage,
            pageSize: page.pageSize,
          } as PageParam);
        },
      },
    },
    rowConfig: {
      keyField: 'id',
      isHover: true,
    },
    toolbarConfig: {
      refresh: true,
    },
  } as VxeTableGridOptions<IotWeisensingApi.Firmware>,
});

/** 固件启停（停用后不可发起新升级） */
async function handleFirmwareToggle(row: IotWeisensingApi.Firmware) {
  const next = row.status === 'ENABLED' ? 'DISABLED' : 'ENABLED';
  await updateWeisensingFirmware({ id: row.id!, status: next });
  ElMessage.success(next === 'ENABLED' ? '固件已启用' : '固件已停用');
  firmwareGridApi.query();
}

/** 固件备注编辑（取消时中止） */
async function handleFirmwareRemark(row: IotWeisensingApi.Firmware) {
  const result = await ElMessageBox.prompt('固件备注', '固件备注', {
    confirmButtonText: '确定',
    cancelButtonText: '取消',
    inputValue: row.remark ?? '',
  }).catch(() => null);
  if (!result) return;
  await updateWeisensingFirmware({ id: row.id!, remark: result.value ?? '' });
  ElMessage.success('备注已更新');
  firmwareGridApi.query();
}

/** 固件删除（被会话引用时后端拦截） */
async function handleFirmwareDelete(row: IotWeisensingApi.Firmware) {
  await deleteWeisensingFirmware(row.id!);
  ElMessage.success('固件已删除');
  firmwareGridApi.query();
}

// ---------- OTA 升级 ----------

const [OtaGrid, otaGridApi] = useVbenVxeGrid({
  gridOptions: {
    columns: useOtaGridColumns(),
    height: 300,
    keepSource: true,
    pagerConfig: {
      pageSize: 5,
    },
    proxyConfig: {
      ajax: {
        query: async ({
          page,
        }: {
          page: { currentPage: number; pageSize: number };
        }) => {
          return await getWeisensingOtaSessionPage({
            pageNo: page.currentPage,
            pageSize: page.pageSize,
            deviceId: selectedDevice.value?.id,
          } as PageParam);
        },
      },
    },
    rowConfig: {
      keyField: 'id',
      isHover: true,
    },
    toolbarConfig: {
      refresh: true,
    },
  } as VxeTableGridOptions<IotWeisensingApi.OtaSession>,
});

/** 取消进行中的升级（终态会话后端拦截） */
async function handleOtaCancel(row: IotWeisensingApi.OtaSession) {
  await cancelWeisensingOta(row.id!);
  ElMessage.success(`会话 #${row.id} 已取消`);
  otaGridApi.query();
}

// ---------- 展示辅助 ----------

/** ElTag 的 type 字面量（命令/OTA 状态色映射用） */
type TagType = 'danger' | 'info' | 'primary' | 'success' | 'warning';

const alarmTypeText: Record<string, string> = {
  BED_ABNORMAL: '在床异常',
  CALL: '呼叫',
  LIQUID: '液体检测',
  OFF_BED: '离床',
  ON_BED: '在床',
  SOS: 'SOS',
};

const commandStatusColor: Record<string, TagType> = {
  ACKED: 'success',
  FAILED: 'danger',
  PENDING: 'info',
  SENT: 'primary',
  TIMEOUT: 'warning',
};

const otaStatusColor: Record<string, TagType> = {
  ANNOUNCED: 'primary',
  CANCELLED: 'info',
  COMPLETE: 'success',
  FAILED: 'danger',
  PENDING: 'info',
  TRANSFERRING: 'primary',
  VERIFIED: 'success',
};

const otaStatusText: Record<string, string> = {
  ANNOUNCED: '已通知',
  CANCELLED: '已取消',
  COMPLETE: '传输完成',
  FAILED: '失败',
  PENDING: '待发起',
  TRANSFERRING: '传输中',
  VERIFIED: '已验证',
};

const otaTriggerText: Record<string, string> = {
  DEVICE: '设备发起',
  MANUAL: '后台发起',
};

/** 进行中的 OTA 会话（取消按钮只对非终态展示） */
const OTA_ACTIVE_STATUSES = new Set(['ANNOUNCED', 'PENDING', 'TRANSFERRING']);

function formatFileSize(size?: number) {
  if (!size) {
    return '-';
  }
  return size >= 1024 * 1024
    ? `${(size / 1024 / 1024).toFixed(2)} MB`
    : `${(size / 1024).toFixed(1)} KB`;
}

const networkTypeText = computed(() =>
  selectedDevice.value?.networkType === 1 ? '4G' : 'WiFi',
);

/** 进入时带 deviceId（设备列表「维护」按钮跳转）：定位选中该设备 */
async function locateFromQuery() {
  const { deviceId } = route.query;
  if (!deviceId) {
    return;
  }
  try {
    selectedDevice.value = await getWeisensingDevice(parseId(deviceId)!);
  } catch {
    // 设备不存在时忽略（页面正常展示列表）
  }
  // 选中成功后滚动定位到维护区（维护区在首屏外，不滚动用户看不到操作按钮）
  if (selectedDevice.value) {
    scrollIntoMaintenance();
  }
}

onMounted(() => {
  locateFromQuery();
  onlinePollTimer = setInterval(refreshSelectedOnline, 10_000);
});
</script>

<template>
  <Page auto-content-height>
    <DeviceFormModal @success="gridApi.query()" />

    <!-- 设备列表 -->
    <Grid table-title="维森设备列表">
      <template #toolbar-actions>
        <ElButton
          type="primary"
          @click="deviceFormModalApi.setData(null).open()"
        >
          录入设备
        </ElButton>
      </template>
      <template #scCode="{ row }">
        <a class="cursor-pointer text-primary" @click="handleSelect(row)">
          {{ row.scCode }}
        </a>
      </template>
      <template #online="{ row }">
        <ElTag :type="row.online ? 'success' : 'info'">
          {{ row.online ? '在线' : '离线' }}
        </ElTag>
      </template>
      <template #appVersionText="{ row }">
        {{ row.appVersionText || '-' }}
      </template>
      <template #serverAddress="{ row }">
        {{ row.serverAddress ? `${row.serverAddress}:${row.serverPort}` : '-' }}
      </template>
      <template #actions="{ row }">
        <TableAction
          :actions="[
            {
              label: '维护',
              type: 'warning',
              link: true,
              auth: ['iot:weisensing-device:query'],
              onClick: handleMaintain.bind(null, row),
            },
            {
              label: '详情',
              type: 'primary',
              link: true,
              auth: ['iot:weisensing-device:query'],
              onClick: handleSelect.bind(null, row),
            },
            {
              label: $t('common.edit'),
              type: 'primary',
              link: true,
              auth: ['iot:weisensing-device:update'],
              onClick: handleEditDevice.bind(null, row),
            },
            {
              label: $t('common.delete'),
              type: 'danger',
              link: true,
              auth: ['iot:weisensing-device:delete'],
              popConfirm: {
                title: $t('ui.actionMessage.deleteConfirm', [row.deviceName]),
                confirm: handleDelete.bind(null, row),
              },
            },
          ]"
        />
      </template>
    </Grid>

    <!-- 选中设备的维护区（操作列「维护」/详情/SC 链接选中后显示） -->
    <ElCard v-if="selectedDevice" ref="maintenanceCardRef" class="mt-3">
      <template #header>
        <div class="flex flex-wrap items-center justify-between gap-2">
          <span class="font-medium">
            设备维护：{{ selectedDevice.deviceName }}（SC
            {{ selectedDevice.scCode }}）
            <ElTag
              v-if="!selectedDevice.online"
              type="info"
              size="small"
              class="ml-1"
            >
              离线 · 命令按钮禁用，设备上线后自动解禁
            </ElTag>
          </span>
          <div class="flex flex-wrap gap-2">
            <ElButton
              size="small"
              :disabled="!selectedDevice.online"
              @click="handleSyncTime"
            >
              时间同步
            </ElButton>
            <ElButton
              size="small"
              :disabled="!selectedDevice.online"
              @click="handleQueryInfo"
            >
              查询信息
            </ElButton>
            <ElButton
              size="small"
              :disabled="!selectedDevice.online"
              @click="handleQueryState"
            >
              查询状态
            </ElButton>
            <ElButton
              size="small"
              :disabled="!selectedDevice.online"
              @click="handleQueryBedState"
            >
              在离床
            </ElButton>
            <ElButton
              size="small"
              :disabled="!selectedDevice.online"
              @click="openWifiForm"
            >
              配 WiFi
            </ElButton>
            <ElButton
              size="small"
              :disabled="!selectedDevice.online"
              @click="openWifiIpForm"
            >
              IP 模式
            </ElButton>
            <ElButton
              size="small"
              :disabled="!selectedDevice.online"
              @click="openConfig"
            >
              改配服务器
            </ElButton>
            <ElButton
              size="small"
              type="danger"
              :disabled="!selectedDevice.online"
              @click="handleReboot"
            >
              远程重启
            </ElButton>
          </div>
        </div>
      </template>

      <ElTabs>
        <ElTabPane key="info" label="设备信息">
          <ElDescriptions :column="3" border size="small">
            <ElDescriptionsItem label="SC 编号">
              {{ selectedDevice.scCode }}
            </ElDescriptionsItem>
            <ElDescriptionsItem label="设备名称">
              {{ selectedDevice.deviceName }}
            </ElDescriptionsItem>
            <ElDescriptionsItem label="备注昵称">
              {{ selectedDevice.nickname || '-' }}
            </ElDescriptionsItem>
            <ElDescriptionsItem label="TCP 在线">
              <ElTag :type="selectedDevice.online ? 'success' : 'info'">
                {{ selectedDevice.online ? '在线' : '离线' }}
              </ElTag>
            </ElDescriptionsItem>
            <ElDescriptionsItem label="固件版本">
              {{ selectedDevice.appVersionText || '-' }}
            </ElDescriptionsItem>
            <ElDescriptionsItem label="网络类型">
              {{ networkTypeText }}
            </ElDescriptionsItem>
            <ElDescriptionsItem label="WiFi SSID">
              {{ selectedDevice.wifiSsid || '-' }}
            </ElDescriptionsItem>
            <ElDescriptionsItem label="连接服务器">
              {{
                selectedDevice.serverAddress
                  ? `${selectedDevice.serverAddress}:${selectedDevice.serverPort}`
                  : '-'
              }}
            </ElDescriptionsItem>
            <ElDescriptionsItem label="最后心跳">
              {{
                selectedDevice.lastHeartbeatTime
                  ? new Date(selectedDevice.lastHeartbeatTime).toLocaleString()
                  : '-'
              }}
            </ElDescriptionsItem>
          </ElDescriptions>
        </ElTabPane>

        <ElTabPane key="alarm" label="告警记录">
          <AlarmGrid table-title="告警记录">
            <template #alarmType="{ row }">
              <ElTag :type="row.alarmType === 'SOS' ? 'danger' : 'warning'">
                {{ alarmTypeText[row.alarmType ?? ''] || row.alarmType }}
              </ElTag>
            </template>
            <template #alarmLevel="{ row }">
              <ElTag :type="row.alarmLevel === 2 ? 'danger' : 'warning'">
                {{ row.alarmLevel === 2 ? '紧急' : '普通' }}
              </ElTag>
            </template>
            <template #handleStatus="{ row }">
              <ElTag :type="row.handleStatus === 1 ? 'success' : 'info'">
                {{ row.handleStatus === 1 ? '已处理' : '未处理' }}
              </ElTag>
            </template>
            <template #alarmActions="{ row }">
              <TableAction
                :actions="[
                  {
                    label: '处理',
                    type: 'primary',
                    link: true,
                    auth: ['iot:weisensing-alarm:handle'],
                    ifShow: row.handleStatus === 0,
                    onClick: handleAlarmProcess.bind(null, row),
                  },
                ]"
              />
            </template>
          </AlarmGrid>
        </ElTabPane>

        <ElTabPane key="command" label="命令日志">
          <CommandGrid table-title="命令日志">
            <template #commandStatus="{ row }">
              <ElTag :type="commandStatusColor[row.status ?? ''] || 'info'">
                {{ row.status }}
              </ElTag>
            </template>
          </CommandGrid>
        </ElTabPane>

        <ElTabPane key="firmware" label="固件库">
          <FirmwareGrid table-title="维森固件库">
            <template #toolbar-actions>
              <ElButton
                type="primary"
                size="small"
                @click="firmwareUploadFormModalApi.open()"
              >
                上传固件
              </ElButton>
            </template>
            <template #versionText="{ row }">
              {{ row.versionText || '-' }}
            </template>
            <template #fileSize="{ row }">
              {{ formatFileSize(row.fileSize) }}
            </template>
            <template #packNum="{ row }">
              {{ row.packNum ?? '-' }} 包 × {{ row.packSize ?? '-' }} B
            </template>
            <template #sha256="{ row }">
              <ElTag v-if="row.sha256" class="max-w-[140px] truncate">
                {{ row.sha256.slice(0, 12) }}…
              </ElTag>
              <span v-else>-</span>
            </template>
            <template #firmwareStatus="{ row }">
              <ElTag :type="row.status === 'ENABLED' ? 'success' : 'info'">
                {{ row.status === 'ENABLED' ? '启用' : '停用' }}
              </ElTag>
            </template>
            <template #firmwareActions="{ row }">
              <TableAction
                :actions="[
                  {
                    label: row.status === 'ENABLED' ? '停用' : '启用',
                    type: 'primary',
                    link: true,
                    auth: ['iot:weisensing-firmware:update'],
                    popConfirm: {
                      title: `确认${row.status === 'ENABLED' ? '停用' : '启用'}固件 ${row.versionText ?? row.id} 吗？`,
                      confirm: handleFirmwareToggle.bind(null, row),
                    },
                  },
                  {
                    label: '备注',
                    type: 'primary',
                    link: true,
                    auth: ['iot:weisensing-firmware:update'],
                    onClick: handleFirmwareRemark.bind(null, row),
                  },
                  {
                    label: $t('common.delete'),
                    type: 'danger',
                    link: true,
                    auth: ['iot:weisensing-firmware:delete'],
                    popConfirm: {
                      title: `确认删除固件 ${row.versionText ?? row.id} 吗？`,
                      confirm: handleFirmwareDelete.bind(null, row),
                    },
                  },
                ]"
              />
            </template>
          </FirmwareGrid>
        </ElTabPane>

        <ElTabPane key="ota" label="OTA 升级">
          <OtaGrid
            :table-title="`OTA 升级会话${selectedDevice ? `（设备 ${selectedDevice.deviceName}）` : ''}`"
          >
            <template #toolbar-actions>
              <ElButton type="primary" size="small" @click="openOtaStart">
                发起升级
              </ElButton>
            </template>
            <template #otaDevice="{ row }">
              {{ row.deviceId ? `#${row.deviceId}` : '-' }}
            </template>
            <template #otaFirmware="{ row }">
              {{ row.firmwareId ? `#${row.firmwareId}` : '-' }}
            </template>
            <template #otaStatus="{ row }">
              <ElTag :type="otaStatusColor[row.status ?? ''] || 'info'">
                {{ otaStatusText[row.status ?? ''] || row.status }}
              </ElTag>
            </template>
            <template #otaProgress="{ row }">
              {{
                row.currentPack === -1 || row.currentPack == null
                  ? '未开始'
                  : `${row.currentPack}/${row.totalPack}`
              }}
            </template>
            <template #otaTrigger="{ row }">
              {{
                otaTriggerText[row.triggerMode ?? ''] || row.triggerMode || '-'
              }}
            </template>
            <template #otaActions="{ row }">
              <TableAction
                :actions="[
                  {
                    label: '取消',
                    type: 'danger',
                    link: true,
                    auth: ['iot:weisensing-ota:cancel'],
                    ifShow: OTA_ACTIVE_STATUSES.has(row.status ?? ''),
                    popConfirm: {
                      title: `确认取消会话 #${row.id} 吗？设备将停止接收后续分包`,
                      confirm: handleOtaCancel.bind(null, row),
                    },
                  },
                ]"
              />
            </template>
          </OtaGrid>
        </ElTabPane>
      </ElTabs>
    </ElCard>

    <!-- 改配服务器弹窗（0x6A） -->
    <ElDialog v-model="configOpen" title="改配服务器指向（0x6A）" width="480px">
      <div class="flex flex-col gap-3 py-2">
        <div class="text-13px text-gray-500">
          设备应用后将主动断开当前连接并重连新服务器；断连本身即视为改配成功（§5.5
          断连旁证）
        </div>
        <div class="flex items-center gap-2">
          <span class="w-20 text-right">服务器地址</span>
          <ElInput
            v-model="configForm.host"
            placeholder="域名或 IP，例如 192.0.2.1"
          />
        </div>
        <div class="flex items-center gap-2">
          <span class="w-20 text-right">端口</span>
          <ElInputNumber
            v-model="configForm.port"
            :min="1"
            :max="65535"
            class="!w-full"
          />
        </div>
      </div>
      <template #footer>
        <ElButton @click="configOpen = false">取消</ElButton>
        <ElButton type="primary" @click="handleConfigConfirm">下发</ElButton>
      </template>
    </ElDialog>

    <!-- 配 WiFi / IP 模式 / 固件上传 / OTA 发起弹窗 -->
    <WifiFormModal @success="commandIssued" />
    <WifiIpFormModal @success="commandIssued" />
    <FirmwareUploadFormModal @success="firmwareGridApi.query()" />
    <OtaStartFormModal @success="otaGridApi.query()" />
  </Page>
</template>
