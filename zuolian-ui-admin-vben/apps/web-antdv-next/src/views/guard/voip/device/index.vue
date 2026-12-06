<script lang="ts" setup>
import type { TableColumnsType } from 'antdv-next';

import type { GuardVoipApi } from '#/api/guard/voip';

import { onMounted, reactive, ref } from 'vue';

import { Button, Card, Input, message, Select, Table, Tag } from 'antdv-next';

import { getVoipDevicePage, reRegisterVoipDevice } from '#/api/guard/voip';

/**
 * VOIP 设备注册管理（05_后台管理交互设计 §2）：每台中控的 wecooper addDevice 注册状态、
 * 手动重试注册（建档懒注册失败时的运维通道）、失败原因展示。行数据为 guard Map 直出（蛇形列）。
 */
const rows = ref<GuardVoipApi.VoipDevice[]>([]);
const total = ref(0);
const loading = ref(false);
const query = reactive({ pageNo: 1, pageSize: 10 });
const statusFilter = ref<null | number>(null);
const nameLike = ref('');
const reRegistering = ref<null | number>(null);

const REGISTER_STATUS: Record<number, { color: string; text: string }> = {
  0: { color: 'default', text: '待注册' },
  1: { color: 'success', text: '已注册' },
  2: { color: 'error', text: '注册失败' },
};

const columns: TableColumnsType = [
  { title: '设备编号', dataIndex: 'device_name', ellipsis: true },
  { title: 'sn', dataIndex: 'sn', width: 150, ellipsis: true },
  { title: 'model_id', dataIndex: 'model_id', width: 120, ellipsis: true },
  { title: '注册状态', key: 'status', width: 100 },
  { title: '注册时间', key: 'register_time', width: 170 },
  { title: '最近失败原因', key: 'last_error', ellipsis: true },
  { title: '操作', key: 'action', width: 120, fixed: 'right' },
];

function formatTime(value: null | string) {
  if (!value) return '—';
  const date = new Date(String(value).replace(' ', 'T'));
  return Number.isNaN(date.getTime())
    ? String(value)
    : date.toLocaleString('zh-CN', { hour12: false });
}

async function load() {
  loading.value = true;
  try {
    const data = await getVoipDevicePage({
      pageNo: query.pageNo,
      pageSize: query.pageSize,
      nameLike: nameLike.value.trim() || undefined,
      status: statusFilter.value ?? undefined,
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

async function handleReRegister(row: GuardVoipApi.VoipDevice) {
  reRegistering.value = row.id;
  try {
    await reRegisterVoipDevice({ deviceName: row.device_name });
    message.success(`设备 ${row.device_name} 注册成功`);
    await load();
  } catch {
    // 失败原因已由拦截器提示；last_error 已落库，刷新可见
    await load();
  } finally {
    reRegistering.value = null;
  }
}

onMounted(load);
</script>

<template>
  <Card title="VOIP 设备注册">
    <div class="mb-4 flex items-center gap-3">
      <Select
        v-model:value="statusFilter"
        allow-clear
        class="w-36"
        placeholder="注册状态"
        :options="[
          { label: '待注册', value: 0 },
          { label: '已注册', value: 1 },
          { label: '注册失败', value: 2 },
        ]"
        @change="handleSearch"
      />
      <Input
        v-model:value="nameLike"
        allow-clear
        class="w-56"
        placeholder="设备编号（XXSH…）模糊"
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
      row-key="id"
      size="small"
      @change="handleTableChange"
    >
      <template #bodyCell="{ column, record }">
        <template v-if="column.key === 'status'">
          <Tag
            :color="REGISTER_STATUS[record.register_status]?.color || 'default'"
          >
            {{
              REGISTER_STATUS[record.register_status]?.text ||
              record.register_status
            }}
          </Tag>
        </template>
        <template v-else-if="column.key === 'register_time'">
          {{ formatTime(record.register_time) }}
        </template>
        <template v-else-if="column.key === 'last_error'">
          <span class="text-red-500">{{ record.last_error || '—' }}</span>
        </template>
        <template v-else-if="column.key === 'action'">
          <Button
            v-if="record.register_status !== 1"
            :loading="reRegistering === record.id"
            danger
            size="small"
            type="link"
            @click="handleReRegister(record as GuardVoipApi.VoipDevice)"
          >
            重新注册
          </Button>
          <span v-else class="text-gray-400">—</span>
        </template>
      </template>
    </Table>
  </Card>
</template>
