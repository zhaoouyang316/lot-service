<script lang="ts" setup>
import type { TableColumnsType } from 'antdv-next';

import type { GuardVoipApi } from '#/api/guard/voip';

import { onMounted, reactive, ref } from 'vue';

import {
  Button,
  Card,
  Descriptions,
  DescriptionsItem,
  Drawer,
  InputNumber,
  Select,
  Table,
  Tag,
} from 'antdv-next';

import { getVoipCallPage } from '#/api/guard/voip';

/**
 * VOIP 通话记录（05_后台管理交互设计 §3）：排查「为什么没接到」——状态/方向/时长/结束原因，
 * 双端上报时间（member_report_time / device_report_time）对账，详情抽屉含时间线。
 */
const rows = ref<GuardVoipApi.VoipCall[]>([]);
const total = ref(0);
const loading = ref(false);
const query = reactive({ pageNo: 1, pageSize: 10 });
const statusFilter = ref<null | number>(null);
const directionFilter = ref<null | number>(null);
const hubFilter = ref<null | number>(null);
const detail = ref<GuardVoipApi.VoipCall | null>(null);
const detailOpen = ref(false);

const STATUS: Record<number, { color: string; text: string }> = {
  10: { color: 'processing', text: '呼叫中' },
  20: { color: 'success', text: '已接通' },
  30: { color: 'default', text: '已结束' },
  40: { color: 'error', text: '未接听' },
  50: { color: 'warning', text: '已拒绝' },
  60: { color: 'default', text: '已取消' },
};
const END_REASON: Record<number, string> = {
  1: '挂断',
  2: '拒接',
  3: '取消',
  4: '超时未接',
  5: '对方忙',
  9: '异常',
};

const columns: TableColumnsType = [
  { title: '通话编号', dataIndex: 'callId', width: 130, ellipsis: true },
  { title: '方向', key: 'direction', width: 90 },
  { title: '家属会员', dataIndex: 'memberId', width: 100 },
  { title: '中控设备', dataIndex: 'hubDeviceId', width: 100 },
  { title: '状态', key: 'status', width: 90 },
  { title: '发起时间', key: 'startTime', width: 170 },
  { title: '时长', key: 'duration', width: 90 },
  { title: '结束原因', key: 'endReason', width: 90 },
  { title: '操作', key: 'action', width: 80, fixed: 'right' },
];

function formatTime(value: null | number) {
  if (!value) return '—';
  const date = new Date(value);
  return Number.isNaN(date.getTime())
    ? '—'
    : date.toLocaleString('zh-CN', { hour12: false });
}

function durationText(row: GuardVoipApi.VoipCall) {
  if (!row.connectTime || !row.endTime) return '—';
  const seconds = Math.max(
    1,
    Math.round((row.endTime - row.connectTime) / 1000),
  );
  return `${Math.floor(seconds / 60)}分${seconds % 60}秒`;
}

async function load() {
  loading.value = true;
  try {
    const data = await getVoipCallPage({
      pageNo: query.pageNo,
      pageSize: query.pageSize,
      status: statusFilter.value ?? undefined,
      direction: directionFilter.value ?? undefined,
      hubDeviceId: hubFilter.value ?? undefined,
    });
    rows.value = data?.list || [];
    total.value = data?.total || 0;
  } catch {
    // 错误已由全局请求拦截器提示
  } finally {
    loading.value = false;
  }
}

function handleSearch() {
  query.pageNo = 1;
  load();
}

function handleTableChange(pagination: {
  current?: number;
  pageSize?: number;
}) {
  query.pageNo = pagination.current || 1;
  query.pageSize = pagination.pageSize || 10;
  load();
}

function openDetail(row: GuardVoipApi.VoipCall) {
  detail.value = row;
  detailOpen.value = true;
}

onMounted(load);
</script>

<template>
  <Card title="VOIP 通话记录">
    <div class="mb-4 flex items-center gap-3">
      <Select
        v-model:value="statusFilter"
        allow-clear
        class="w-32"
        placeholder="状态"
        :options="
          Object.entries(STATUS).map(([value, item]) => ({
            label: item.text,
            value: Number(value),
          }))
        "
        @change="handleSearch"
      />
      <Select
        v-model:value="directionFilter"
        allow-clear
        class="w-36"
        placeholder="方向"
        :options="[
          { label: '家属呼设备', value: 1 },
          { label: '设备呼家属', value: 2 },
        ]"
        @change="handleSearch"
      />
      <InputNumber
        v-model:value="hubFilter"
        :min="1"
        class="w-40"
        placeholder="中控设备 ID"
        @press-enter="handleSearch"
      />
      <Button type="primary" @click="handleSearch">查询</Button>
    </div>
    <Table
      :columns="columns"
      :data-source="rows"
      :loading="loading"
      :pagination="{
        current: query.pageNo,
        pageSize: query.pageSize,
        total,
        showSizeChanger: true,
        showTotal: (t: number) => `共 ${t} 条`,
      }"
      row-key="callId"
      size="small"
      @change="handleTableChange"
    >
      <template #bodyCell="{ column, record }">
        <template v-if="column.key === 'direction'">
          {{ record.direction === 1 ? '呼出 ↗' : '呼入 ↙' }}
        </template>
        <template v-else-if="column.key === 'status'">
          <Tag :color="STATUS[record.status]?.color || 'default'">
            {{ STATUS[record.status]?.text || record.status }}
          </Tag>
        </template>
        <template v-else-if="column.key === 'startTime'">
          {{ formatTime(record.startTime) }}
        </template>
        <template v-else-if="column.key === 'duration'">
          {{ durationText(record as GuardVoipApi.VoipCall) }}
        </template>
        <template v-else-if="column.key === 'endReason'">
          {{
            record.endReason
              ? END_REASON[record.endReason] || record.endReason
              : '—'
          }}
        </template>
        <template v-else-if="column.key === 'action'">
          <Button
            size="small"
            type="link"
            @click="openDetail(record as GuardVoipApi.VoipCall)"
          >
            详情
          </Button>
        </template>
      </template>
    </Table>

    <Drawer v-model:open="detailOpen" title="通话详情" width="420">
      <Descriptions v-if="detail" :column="1" bordered size="small">
        <DescriptionsItem label="通话编号">
          {{ detail.callId }}
        </DescriptionsItem>
        <DescriptionsItem label="方向">
          {{
            detail.direction === 1 ? '家属呼设备（呼出）' : '设备呼家属（呼入）'
          }}
        </DescriptionsItem>
        <DescriptionsItem label="家属会员">
          {{ detail.memberId }}
        </DescriptionsItem>
        <DescriptionsItem label="中控设备">
          {{ detail.hubDeviceId }}
        </DescriptionsItem>
        <DescriptionsItem label="状态">
          {{ STATUS[detail.status]?.text || detail.status }}
        </DescriptionsItem>
        <DescriptionsItem label="发起">
          {{ formatTime(detail.startTime) }}
        </DescriptionsItem>
        <DescriptionsItem label="接通">
          {{ formatTime(detail.connectTime) }}
        </DescriptionsItem>
        <DescriptionsItem label="结束">
          {{ formatTime(detail.endTime) }}
        </DescriptionsItem>
        <DescriptionsItem label="时长">
          {{ durationText(detail) }}
        </DescriptionsItem>
        <DescriptionsItem label="结束原因">
          {{
            detail.endReason
              ? END_REASON[detail.endReason] || detail.endReason
              : '—'
          }}
        </DescriptionsItem>
      </Descriptions>
      <div v-if="detail" class="mt-4 text-xs text-gray-500">
        双端上报对账（排查用）：家属端
        {{ formatTime(detail.memberReportTime) }} ｜ 设备端
        {{ formatTime(detail.deviceReportTime) }}；双端都未上报时由 60
        秒兜底任务闭合为未接听。
      </div>
    </Drawer>
  </Card>
</template>
