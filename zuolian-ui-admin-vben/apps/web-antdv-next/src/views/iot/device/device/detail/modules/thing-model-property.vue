<!-- 设备属性管理 -->
<script lang="ts" setup>
import type { VxeTableGridOptions } from '#/adapter/vxe-table';
import type { IotDeviceApi } from '#/api/iot/device/device';
import type { MonitoringStatus } from '#/api/iot/third-party';

import {
  nextTick,
  onActivated,
  onBeforeUnmount,
  onDeactivated,
  onMounted,
  reactive,
  ref,
  watch,
} from 'vue';

import { IconifyIcon } from '@vben/icons';
import { formatDateTime } from '@vben/utils';

import {
  Alert,
  Button,
  Card,
  Divider,
  Input,
  Popconfirm,
  SpaceCompact,
  Switch,
  Tag,
} from 'antdv-next';

import { useVbenVxeGrid } from '#/adapter/vxe-table';
import { getLatestDeviceProperties } from '#/api/iot/device/device';
import { getMonitoringStatus, monitoringCommand } from '#/api/iot/third-party';

import CommunicationStatus from '../../components/communication-status.vue';
import DeviceDetailsThingModelPropertyHistory from './thing-model-property-history.vue';

const props = defineProps<{ deviceId: number; deviceType?: number }>();
const monitor = ref<MonitoringStatus>({ status: 'idle' });
const commandBusy = ref<'' | 'start' | 'stop'>('');
const commandError = ref('');
const commandNotice = ref('');
const monitoringLabels: Record<MonitoringStatus['status'], string> = {
  idle: '尚未通过本平台启动',
  starting: '启动中',
  monitoring: '供应商已确认启动',
  stopping: '停止中',
  stopped: '供应商已确认停止',
  completed: '已收到检测完成通知',
  unknown: '命令结果待确认',
};
let monitoringTimer: ReturnType<typeof setInterval> | undefined;
let monitoringRefreshing = false;
function startCommunicationPolling() {
  if (props.deviceType === 3 && !monitoringTimer)
    monitoringTimer = setInterval(() => {
      void refreshMonitoring().catch(() => {});
    }, 2000);
}
function stopCommunicationPolling() {
  if (monitoringTimer) clearInterval(monitoringTimer);
  monitoringTimer = undefined;
}
onActivated(() => {
  startCommunicationPolling();
  void refreshMonitoringOnEntry();
});
onDeactivated(stopCommunicationPolling);

async function refreshMonitoring() {
  if (props.deviceType !== 3 || monitoringRefreshing) return;
  monitoringRefreshing = true;
  const id = props.deviceId;
  try {
    const result = await getMonitoringStatus(id);
    if (id === props.deviceId) monitor.value = result;
  } catch (error) {
    monitor.value = {
      ...monitor.value,
      communicationLevel: 'unknown',
      communicationLabel: '通信状态获取失败',
    };
    throw error;
  } finally {
    monitoringRefreshing = false;
  }
}
// Page entry and polling only read. Automatic recovery is owned by the IoT scheduler.
async function refreshMonitoringOnEntry() {
  try {
    await refreshMonitoring();
  } catch (error) {
    commandError.value =
      error instanceof Error ? error.message : '监测状态读取失败';
  }
}
async function handleMonitoring(action: 'start' | 'stop') {
  if (commandBusy.value) return;
  commandBusy.value = action;
  commandError.value = '';
  commandNotice.value = '';
  try {
    monitor.value = await monitoringCommand(props.deviceId, action);
    commandNotice.value =
      action === 'start'
        ? '供应商已确认启动，请等待实时数据上报。'
        : '供应商已确认停止本轮监测。';
    await getList();
  } catch (error) {
    commandError.value =
      error instanceof Error ? error.message : '操作失败，请核对监测状态。';
  } finally {
    try {
      await refreshMonitoring();
    } catch {
      /* 保留现有结果，不能把查询失败当作命令失败 */
    }
    commandBusy.value = '';
  }
}

const loading = ref(true); // 列表的加载中
const list = ref<IotDeviceApi.DevicePropertyDetail[]>([]); // 显示的列表数据
const filterList = ref<IotDeviceApi.DevicePropertyDetail[]>([]); // 完整的数据列表
const queryParams = reactive({
  keyword: '' as string,
}); // 查询参数
const autoRefresh = ref(false); // 自动刷新开关
let autoRefreshTimer: any = null; // 定时器
const viewMode = ref<'card' | 'list'>('card'); // 视图模式状态

/** Grid 列定义 */
function useGridColumns(): VxeTableGridOptions<IotDeviceApi.DevicePropertyDetail>['columns'] {
  return [
    {
      field: 'identifier',
      title: '属性标识符',
    },
    {
      field: 'name',
      title: '属性名称',
    },
    {
      field: 'dataType',
      title: '数据类型',
    },
    {
      field: 'value',
      title: '属性值',
      slots: { default: 'value' },
    },
    {
      field: 'updateTime',
      title: '更新时间',
      width: 180,
      slots: { default: 'updateTime' },
    },
    {
      title: '操作',
      width: 120,
      fixed: 'right',
      slots: { default: 'actions' },
    },
  ];
}

/** 创建 Grid 实例 */
const [Grid, gridApi] = useVbenVxeGrid({
  gridOptions: {
    columns: useGridColumns(),
    height: 'auto',
    rowConfig: {
      keyField: 'identifier',
      isHover: true,
    },
    proxyConfig: {
      ajax: {
        query: async () => {
          if (!props.deviceId) {
            return { list: [], total: 0 };
          }
          const data = await getLatestDeviceProperties({
            deviceId: props.deviceId,
            identifier: undefined,
            name: undefined,
          });
          // 筛选数据
          let filteredData = data;
          if (queryParams.keyword.trim()) {
            const keyword = queryParams.keyword.toLowerCase();
            filteredData = data.filter(
              (item: IotDeviceApi.DevicePropertyDetail) =>
                item.identifier?.toLowerCase().includes(keyword) ||
                item.name?.toLowerCase().includes(keyword),
            );
          }
          // 更新本地列表用于卡片视图
          filterList.value = data;
          list.value = filteredData;
          return {
            list: filteredData,
            total: filteredData.length,
          };
        },
      },
    },
    toolbarConfig: {
      refresh: false,
      search: false,
    },
    pagerConfig: {
      enabled: false,
    },
  } as VxeTableGridOptions<IotDeviceApi.DevicePropertyDetail>,
});

// 包装 gridApi.query() 方法，统一列表视图和卡片视图的查询接口
gridApi.query = async () => {
  if (viewMode.value === 'list') {
    // 列表视图：手动获取数据并加载到 Grid
    if (!props.deviceId) {
      return;
    }
    const data = await getLatestDeviceProperties({
      deviceId: props.deviceId,
      identifier: undefined,
      name: undefined,
    });
    const dataArray = Array.isArray(data) ? data : [];
    let filteredData = dataArray;
    if (queryParams.keyword.trim()) {
      const keyword = queryParams.keyword.toLowerCase();
      filteredData = dataArray.filter(
        (item: IotDeviceApi.DevicePropertyDetail) =>
          item.identifier?.toLowerCase().includes(keyword) ||
          item.name?.toLowerCase().includes(keyword),
      );
    }
    filterList.value = dataArray;
    list.value = filteredData;
    // 直接加载数据到 Grid
    if (gridApi.grid) {
      gridApi.grid.loadData(filteredData);
    }
  } else {
    // 卡片视图：调用 getList 方法
    await getList();
  }
};

/** 查询列表 */
async function getList() {
  loading.value = true;
  try {
    if (viewMode.value === 'list') {
      await gridApi.query();
    } else {
      // 卡片视图：手动获取数据
      const params = {
        deviceId: props.deviceId,
        identifier: undefined as string | undefined,
        name: undefined as string | undefined,
      };
      filterList.value = await getLatestDeviceProperties(params);
      handleFilter();
    }
  } finally {
    loading.value = false;
  }
}

/** 前端筛选数据 */
function handleFilter() {
  if (queryParams.keyword.trim()) {
    const keyword = queryParams.keyword.toLowerCase();
    list.value = filterList.value.filter(
      (item: IotDeviceApi.DevicePropertyDetail) =>
        item.identifier?.toLowerCase().includes(keyword) ||
        item.name?.toLowerCase().includes(keyword),
    );
  } else {
    list.value = filterList.value;
  }
}

/** 搜索按钮操作 */
function handleQuery() {
  if (viewMode.value === 'list') {
    gridApi.query();
  } else {
    handleFilter();
  }
}

/** 搜索关键词变化 */
function handleKeywordChange(event: Event) {
  if (!(event.target as HTMLInputElement).value) {
    handleQuery();
  }
}

/** 视图切换 */
async function handleViewModeChange(mode: 'card' | 'list') {
  if (viewMode.value === mode) {
    return;
  }
  viewMode.value = mode;
  await nextTick();
  gridApi.query();
}

/** 历史操作 */
const historyRef = ref();
function openHistory(deviceId: number, identifier: string, dataType: string) {
  historyRef.value.open(deviceId, identifier, dataType);
}

/** 格式化属性值和单位 */
function formatValueWithUnit(item: IotDeviceApi.DevicePropertyDetail) {
  if (item.value === null || item.value === undefined || item.value === '') {
    return '-';
  }
  const unitName = item.dataSpecs?.unitName;
  return unitName ? `${item.value} ${unitName}` : item.value;
}

/** 监听自动刷新 */
watch(autoRefresh, (newValue) => {
  if (newValue) {
    autoRefreshTimer = setInterval(() => {
      gridApi.query();
    }, 5000);
  } else {
    clearInterval(autoRefreshTimer);
    autoRefreshTimer = null;
  }
});

/** 监听设备标识变化 */
watch(
  () => props.deviceId,
  (newValue) => {
    if (newValue) {
      gridApi.query();
      void refreshMonitoringOnEntry();
    }
  },
);

/** 初始化 */
onMounted(async () => {
  if (props.deviceId) {
    await nextTick();
    gridApi.query();
    void refreshMonitoringOnEntry();
    startCommunicationPolling();
  }
});

/** 组件卸载时清除定时器 */
onBeforeUnmount(() => {
  stopCommunicationPolling();
  if (autoRefreshTimer) {
    clearInterval(autoRefreshTimer);
    autoRefreshTimer = null;
  }
});
</script>

<template>
  <div class="min-w-0">
    <div v-if="props.deviceType === 3" class="mb-4 space-y-3">
      <div class="flex flex-wrap items-center gap-3">
        <Popconfirm
          title="确认对这台设备开始一轮监测？"
          :disabled="
            !!commandBusy ||
            ['starting', 'monitoring', 'stopping', 'unknown'].includes(
              monitor.status,
            )
          "
          @confirm="handleMonitoring('start')"
        >
          <Button
            v-access:code="['iot:device:update']"
            type="primary"
            :loading="commandBusy === 'start'"
            :disabled="
              !!commandBusy ||
              ['starting', 'monitoring', 'stopping', 'unknown'].includes(
                monitor.status,
              )
            "
            >
开始监测
</Button>
        </Popconfirm>
        <Popconfirm
          title="确认停止当前报告对应的监测？"
          :disabled="
            !!commandBusy ||
            !monitor.reportId ||
            ['stopped', 'completed'].includes(monitor.status)
          "
          @confirm="handleMonitoring('stop')"
        >
          <Button
            v-access:code="['iot:device:update']"
            danger
            :loading="commandBusy === 'stop'"
            :disabled="
              !!commandBusy ||
              !monitor.reportId ||
              ['stopped', 'completed'].includes(monitor.status)
            "
            >
停止监测
</Button>
        </Popconfirm>
        <span>{{ monitoringLabels[monitor.status] }}</span>
        <CommunicationStatus :value="monitor" />
        <span v-if="monitor.reportId" class="break-all text-muted-foreground">报告号：{{ monitor.reportId }}</span>
        <Button
          type="link"
          :disabled="!!commandBusy"
          @click="
            refreshMonitoring().catch(() => {
              commandError = '监测状态读取失败';
            })
          "
          >
刷新监测状态
</Button>
      </div>
      <Alert
        v-if="
          ['delayed', 'abnormal', 'timeout'].includes(
            monitor.communicationLevel || '',
          )
        "
        :type="monitor.communicationLevel === 'timeout' ? 'error' : 'warning'"
        show-icon
        :message="`${monitor.communicationLabel}：已 ${monitor.communicationGapSeconds || '0'} 秒未收到本轮有效体征数据`"
        description="通信超时不代表设备断电；停止或完成检测后不继续计时。"
      />
      <Alert
        v-if="commandError || monitor.error"
        type="error"
        show-icon
        :message="commandError || monitor.error"
      />
      <Alert
        v-else-if="commandNotice"
        type="success"
        show-icon
        :message="commandNotice"
      />
    </div>
    <!-- 搜索工作栏 -->
    <div class="mb-4 flex flex-wrap items-center justify-between gap-4">
      <div class="flex min-w-0 flex-wrap items-center gap-4">
        <Input
          v-model:value="queryParams.keyword"
          allow-clear
          placeholder="请输入属性名称、标识符"
          class="w-full sm:w-60"
          @change="handleKeywordChange"
          @press-enter="handleQuery"
        />
        <Switch
          v-model:checked="autoRefresh"
          checked-children="定时刷新"
          un-checked-children="定时刷新"
        />
      </div>
      <SpaceCompact>
        <Button
          :type="viewMode === 'card' ? 'primary' : 'default'"
          @click="handleViewModeChange('card')"
        >
          <IconifyIcon icon="ep:grid" />
        </Button>
        <Button
          :type="viewMode === 'list' ? 'primary' : 'default'"
          @click="handleViewModeChange('list')"
        >
          <IconifyIcon icon="ep:list" />
        </Button>
      </SpaceCompact>
    </div>

    <!-- 分隔线 -->
    <Divider style="margin: 16px 0" />

    <!-- 卡片视图 -->
    <template v-if="viewMode === 'card'">
      <div v-loading="loading" class="property-grid">
        <div v-for="item in list" :key="item.identifier" class="min-w-0">
          <Card
            :styles="{ body: { padding: '0' } }"
            class="relative h-full overflow-hidden transition-colors"
          >
            <!-- 添加渐变背景层 -->
            <div
              class="pointer-events-none absolute left-0 right-0 top-0 h-12 bg-gradient-to-b from-muted to-transparent"
            ></div>
            <div class="relative p-4">
              <!-- 标题区域 -->
              <div class="mb-3 flex flex-wrap items-center gap-y-2">
                <div class="mr-2.5 flex items-center">
                  <IconifyIcon class="text-lg text-primary" icon="ep:cpu" />
                </div>
                <div class="min-w-0 flex-1 break-all text-base font-bold">
                  {{ item.name }}
                </div>
                <!-- 标识符 -->
                <div class="max-w-full min-w-0 inline-flex items-center">
                  <Tag
                    color="blue"
                    size="small"
                    class="max-w-full whitespace-normal break-all"
                  >
                    {{ item.identifier }}
                  </Tag>
                </div>
                <!-- 数据类型标签 -->
                <div class="max-w-full min-w-0 inline-flex items-center">
                  <Tag size="small">
                    {{ item.dataType }}
                  </Tag>
                </div>
                <!-- 数据图标 - 可点击 -->
                <div
                  class="flex h-8 w-8 shrink-0 cursor-pointer items-center justify-center rounded-full transition-colors hover:bg-blue-50"
                  @click="
                    openHistory(props.deviceId, item.identifier, item.dataType)
                  "
                >
                  <IconifyIcon
                    class="text-lg text-primary"
                    icon="ep:data-line"
                  />
                </div>
              </div>

              <!-- 信息区域 -->
              <div class="break-all text-sm">
                <div class="mb-2.5 last:mb-0">
                  <span class="mr-2.5 text-muted-foreground">属性值</span>
                  <span class="font-bold text-foreground">
                    {{ formatValueWithUnit(item) }}
                  </span>
                </div>
                <div class="mb-2.5 last:mb-0">
                  <span class="mr-2.5 text-muted-foreground">更新时间</span>
                  <span class="text-sm text-foreground">
                    {{
                      item.updateTime ? formatDateTime(item.updateTime) : '-'
                    }}
                  </span>
                </div>
              </div>
            </div>
          </Card>
        </div>
      </div>
    </template>

    <!-- 列表视图 -->
    <Grid v-show="viewMode === 'list'">
      <template #value="{ row }">
        {{ formatValueWithUnit(row) }}
      </template>
      <template #updateTime="{ row }">
        {{ row.updateTime ? formatDateTime(row.updateTime) : '-' }}
      </template>
      <template #actions="{ row }">
        <Button
          type="link"
          @click="openHistory(props.deviceId, row.identifier, row.dataType)"
        >
          查看数据
        </Button>
      </template>
    </Grid>

    <!-- 表单弹窗：添加/修改 -->
    <DeviceDetailsThingModelPropertyHistory
      ref="historyRef"
      :device-id="props.deviceId"
      :device-type="props.deviceType"
    />
  </div>
</template>
<style scoped>
.property-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 320px), 1fr));
  gap: 16px;
}
</style>
