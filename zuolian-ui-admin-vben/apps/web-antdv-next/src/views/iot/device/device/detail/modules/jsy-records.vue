<script lang="ts" setup>
import type { VxeTableGridOptions } from '#/adapter/vxe-table';
import type { IotJsyApi } from '#/api/iot/jsy';

import { onMounted, ref, watch } from 'vue';

import { formatDateTime } from '@vben/utils';

import { Card, Empty, Tabs, Tag } from 'antdv-next';

import { useVbenVxeGrid } from '#/adapter/vxe-table';
import {
  getJsyBpHrPage,
  getJsyLatest,
  getJsyTrainingPage,
} from '#/api/iot/jsy';

/**
 * [IOT-DEPLOY] 及时优设备详情「测量记录」tab。
 * 数据源：MySQL 记录表（设计稿 §2-§4：概览卡 + 训练/血压心率双列表；无 mobile/userName，Q7）。
 * 镜像 message.vue 的 grid 范式（proxyConfig 分页 + 固定高度，父容器无固定高度）。
 */
const props = defineProps<{
  deviceId: number;
}>();

const latest = ref<IotJsyApi.Latest>({});
const activeList = ref('training');

/** 状态 Tag 颜色（OK=绿 / STOP=灰 / EE1·EE2=红；未知值兜底默认色） */
function stateColor(state?: string) {
  if (state === 'OK') return 'success';
  if (state === 'STOP') return 'default';
  if (state?.startsWith('EE')) return 'error';
  return 'default';
}

/** 上报方式 Tag */
function uploadMethodText(method?: number) {
  if (method === 1) return 'WiFi 直连';
  if (method === 2) return '蓝牙';
  return '-';
}

/** 血压组合展示（如 120/80） */
function bp(sbp?: number, dbp?: number) {
  if (sbp == null && dbp == null) return '-';
  return `${sbp ?? '-'}/${dbp ?? '-'}`;
}

async function loadLatest() {
  if (!props.deviceId) return;
  try {
    latest.value = await getJsyLatest(props.deviceId);
  } catch {
    latest.value = {};
  }
}

/** 训练记录 Grid 列（设计稿 §3） */
function trainingColumns(): VxeTableGridOptions<IotJsyApi.TrainingRecord>['columns'] {
  return [
    { field: 'recordId', title: '记录号', width: 130 },
    { field: 'trainDuration', title: '训练时长(分钟)', width: 120 },
    { field: 'pressure', title: '训练压力', width: 100 },
    { field: 'mode', title: '模式', width: 110 },
    { field: 'program', title: '方案', width: 100 },
    {
      field: 'trainState',
      title: '状态',
      width: 90,
      slots: { default: 'trainState' },
    },
    { field: 'startTime', title: '开始时间', width: 170 },
    { field: 'endTime', title: '结束时间', width: 170 },
    {
      field: 'uploadMethod',
      title: '上报方式',
      width: 110,
      slots: { default: 'uploadMethod' },
    },
    {
      field: 'receiveTime',
      title: '接收时间',
      width: 170,
      formatter: ({ cellValue }) => formatDateTime(cellValue as any) || '-',
    },
  ];
}

/** 血压心率 Grid 列（设计稿 §4） */
function bphrColumns(): VxeTableGridOptions<IotJsyApi.BpHrRecord>['columns'] {
  return [
    { field: 'recordId', title: '记录号', width: 130 },
    {
      field: 'sbpLeft',
      title: '左臂血压(mmHg)',
      width: 130,
      slots: { default: 'bpLeft' },
    },
    {
      field: 'sbpRight',
      title: '右臂血压(mmHg)',
      width: 130,
      slots: { default: 'bpRight' },
    },
    { field: 'heartRate', title: '心率(bpm)', width: 110 },
    { field: 'measureTime', title: '测量时间', width: 170 },
    {
      field: 'uploadMethod',
      title: '上报方式',
      width: 110,
      slots: { default: 'uploadMethod' },
    },
    {
      field: 'receiveTime',
      title: '接收时间',
      width: 170,
      formatter: ({ cellValue }) => formatDateTime(cellValue as any) || '-',
    },
  ];
}

const [TrainingGrid, trainingGridApi] = useVbenVxeGrid({
  gridOptions: {
    columns: trainingColumns(),
    // 详情页 Tab 的父容器没有固定高度（与 message.vue 同约束）
    height: 480,
    minHeight: 320,
    autoResize: true,
    showOverflow: false,
    proxyConfig: {
      ajax: {
        query: async ({ page }) => {
          if (!props.deviceId || activeList.value !== 'training') {
            return { list: [], total: 0 };
          }
          return await getJsyTrainingPage({
            pageNo: page.currentPage,
            pageSize: page.pageSize,
            deviceId: props.deviceId,
          });
        },
      },
    },
    toolbarConfig: { refresh: false, search: false },
    pagerConfig: { enabled: true },
  } as VxeTableGridOptions,
});

const [BpHrGrid, bpHrGridApi] = useVbenVxeGrid({
  gridOptions: {
    columns: bphrColumns(),
    height: 480,
    minHeight: 320,
    autoResize: true,
    showOverflow: false,
    proxyConfig: {
      ajax: {
        query: async ({ page }) => {
          if (!props.deviceId || activeList.value !== 'bphr') {
            return { list: [], total: 0 };
          }
          return await getJsyBpHrPage({
            pageNo: page.currentPage,
            pageSize: page.pageSize,
            deviceId: props.deviceId,
          });
        },
      },
    },
    toolbarConfig: { refresh: false, search: false },
    pagerConfig: { enabled: true },
  } as VxeTableGridOptions,
});

function handleTabChange(key: number | string) {
  // 惰性加载：切到对应列表才发起查询
  if (key === 'training') trainingGridApi.query();
  else if (key === 'bphr') bpHrGridApi.query();
}

watch(
  () => props.deviceId,
  (newValue) => {
    if (newValue) {
      loadLatest();
      trainingGridApi.query();
    }
  },
);

onMounted(() => {
  if (props.deviceId) {
    loadLatest();
    trainingGridApi.query();
  }
});
</script>

<template>
  <div class="jsy-records">
    <!-- ① 概览卡：最近一次测量（设计稿 §2） -->
    <div class="latest-cards">
      <Card size="small" title="血压 · 心率（最近一次）">
        <template v-if="latest.bphr">
          <div class="bp-line">
            <span>左臂</span>
            <span class="bp-value">{{
              bp(latest.bphr.sbpLeft, latest.bphr.dbpLeft)
            }}</span>
            <span>mmHg</span>
          </div>
          <div class="bp-line">
            <span>右臂</span>
            <span class="bp-value">{{
              bp(latest.bphr.sbpRight, latest.bphr.dbpRight)
            }}</span>
            <span>mmHg</span>
          </div>
          <div class="bp-line">
            <span>心率</span>
            <span class="bp-value">{{ latest.bphr.heartRate ?? '-' }}</span>
            <span>bpm</span>
          </div>
          <div class="bp-time">
            测量时间：{{ latest.bphr.measureTime || '-' }}
          </div>
        </template>
        <Empty v-else description="暂无测量记录" />
      </Card>
      <Card size="small" title="训练（最近一次）">
        <template v-if="latest.training">
          <div class="bp-line">
            <span>时长</span>
            <span class="bp-value">{{
              latest.training.trainDuration ?? '-'
            }}</span>
            <span>分钟</span>
          </div>
          <div class="bp-line">
            <span>压力</span>
            <span class="bp-value">{{ latest.training.pressure ?? '-' }}</span>
          </div>
          <div class="bp-line">
            <span>模式</span>
            <span class="bp-value">{{ latest.training.mode || '-' }}</span>
            <span>{{ latest.training.program || '' }}</span>
          </div>
          <div class="bp-time">
            结束时间：{{
              latest.training.endTime || latest.training.occurredTime || '-'
            }}
          </div>
        </template>
        <Empty v-else description="暂无训练记录" />
      </Card>
    </div>

    <!-- ② 记录列表（内嵌小 Tab） -->
    <Tabs
      v-model:active-key="activeList"
      size="small"
      @change="handleTabChange"
    >
      <Tabs.TabPane key="training" tab="训练记录">
        <TrainingGrid>
          <template #trainState="{ row }">
            <Tag :color="stateColor(row.trainState)">
              {{ row.trainState || '-' }}
            </Tag>
          </template>
          <template #uploadMethod="{ row }">
            <Tag>{{ uploadMethodText(row.uploadMethod) }}</Tag>
          </template>
        </TrainingGrid>
      </Tabs.TabPane>
      <Tabs.TabPane key="bphr" tab="血压心率">
        <BpHrGrid>
          <template #bpLeft="{ row }">
            {{ bp(row.sbpLeft, row.dbpLeft) }}
          </template>
          <template #bpRight="{ row }">
            {{ bp(row.sbpRight, row.dbpRight) }}
          </template>
          <template #uploadMethod="{ row }">
            <Tag>{{ uploadMethodText(row.uploadMethod) }}</Tag>
          </template>
        </BpHrGrid>
      </Tabs.TabPane>
    </Tabs>
  </div>
</template>

<style scoped>
.latest-cards {
  display: flex;
  gap: 12px;
  margin-bottom: 12px;
}

.latest-cards > :deep(.ant-card) {
  flex: 1;
  min-width: 0;
}

.bp-line {
  display: flex;
  gap: 8px;
  align-items: baseline;
  margin-bottom: 4px;
  color: var(--ant-color-text-secondary);
}

.bp-value {
  font-size: 20px;
  font-weight: 600;
  color: var(--ant-color-text);
}

.bp-time {
  margin-top: 8px;
  font-size: 12px;
  color: var(--ant-color-text-tertiary);
}
</style>
