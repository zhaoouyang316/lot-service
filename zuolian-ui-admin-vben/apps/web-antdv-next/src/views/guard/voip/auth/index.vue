<script lang="ts" setup>
import type { TableColumnsType } from 'antdv-next';

import type { GuardVoipApi } from '#/api/guard/voip';

import { onMounted, reactive, ref } from 'vue';

import { Button, Card, InputNumber, Select, Table, Tag } from 'antdv-next';

import { getVoipAuthPage } from '#/api/guard/voip';

/**
 * VOIP 授权关系（05_后台管理交互设计 §4）：家属×中控的微信授权镜像（只读——
 * 权威在微信侧，本表为小程序授权回调自报缓存，不做后台改授权）。
 */
const rows = ref<GuardVoipApi.VoipAuth[]>([]);
const total = ref(0);
const loading = ref(false);
const query = reactive({ pageNo: 1, pageSize: 10 });
const statusFilter = ref<null | number>(null);
const hubFilter = ref<null | number>(null);

const AUTH_STATUS: Record<number, { color: string; text: string }> = {
  0: { color: 'default', text: '未授权' },
  1: { color: 'success', text: '已授权' },
};

const columns: TableColumnsType = [
  { title: '家属会员', dataIndex: 'member_id', width: 120 },
  { title: '中控设备', dataIndex: 'hub_device_id', width: 120 },
  { title: '授权状态', key: 'status', width: 100 },
  { title: '授权时间', key: 'auth_time', width: 170 },
  { title: '取消时间', key: 'cancel_time', width: 170 },
  { title: '更新时间', key: 'update_time', width: 170 },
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
    const data = await getVoipAuthPage({
      pageNo: query.pageNo,
      pageSize: query.pageSize,
      status: statusFilter.value ?? undefined,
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

onMounted(load);
</script>

<template>
  <Card title="VOIP 授权关系">
    <div class="mb-4 flex items-center gap-3">
      <Select
        v-model:value="statusFilter"
        allow-clear
        class="w-32"
        placeholder="授权状态"
        :options="[
          { label: '未授权', value: 0 },
          { label: '已授权', value: 1 },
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
      row-key="id"
      size="small"
      @change="handleTableChange"
    >
      <template #bodyCell="{ column, record }">
        <template v-if="column.key === 'status'">
          <Tag :color="AUTH_STATUS[record.auth_status]?.color || 'default'">
            {{ AUTH_STATUS[record.auth_status]?.text || record.auth_status }}
          </Tag>
        </template>
        <template v-else-if="column.key === 'auth_time'">
          {{ formatTime(record.auth_time) }}
        </template>
        <template v-else-if="column.key === 'cancel_time'">
          {{ formatTime(record.cancel_time) }}
        </template>
        <template v-else-if="column.key === 'update_time'">
          {{ formatTime(record.update_time) }}
        </template>
      </template>
    </Table>
  </Card>
</template>
