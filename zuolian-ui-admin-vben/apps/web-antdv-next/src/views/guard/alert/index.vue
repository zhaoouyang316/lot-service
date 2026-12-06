<script lang="ts" setup>
import type { TableColumnsType } from 'antdv-next';

import type { GuardAlertApi } from '#/api/guard/alert';

import { onMounted, reactive, ref } from 'vue';

import {
  Button,
  Card,
  Descriptions,
  DescriptionsItem,
  Drawer,
  message,
  Modal,
  Select,
  Table,
  Tag,
  TextArea,
} from 'antdv-next';

import { getGuardAlertPage, handleGuardAlert } from '#/api/guard/alert';

/**
 * 守护告警管理（2026-11-24 三源泛化）：云帆跌倒雷达 FALL/HEARTBEAT/HELP 三类告警的租户级总览。
 * 列表筛选（类型/处理状态）+ 详情抽屉（告警快照/推送诊断）+ 行内处理（已确认/误报，04 §7.3 一期人工处理）。
 * [IOT-DEPLOY] owner=guard-server; modes=integrated,standalone。
 */
const rows = ref<GuardAlertApi.Alert[]>([]);
const total = ref(0);
const loading = ref(false);
const query = reactive({ pageNo: 1, pageSize: 10 });
const alertTypeFilter = ref<null | string>(null);
const handleStatusFilter = ref<null | string>(null);

const detail = ref<GuardAlertApi.Alert | null>(null);
const detailOpen = ref(false);

/** 处理弹窗 */
const handleTarget = ref<GuardAlertApi.Alert | null>(null);
const handleOpen = ref(false);
const handleForm = reactive<{ handleStatus: string; remark: string }>({
  handleStatus: 'CONFIRMED',
  remark: '',
});
const handling = ref(false);

const ALERT_TYPE: Record<string, { color: string; text: string }> = {
  FALL: { color: 'error', text: '跌倒' },
  HEARTBEAT: { color: 'warning', text: '心跳异常' },
  HELP: { color: 'error', text: '语音呼救' },
};
const HANDLE_STATUS: Record<string, { color: string; text: string }> = {
  UNHANDLED: { color: 'processing', text: '未处理' },
  CONFIRMED: { color: 'success', text: '已确认' },
  FALSE_ALARM: { color: 'default', text: '误报' },
};
const NOTIFY_STATUS: Record<string, string> = {
  WAITING: '待推送（二期）',
  PUSHING: '推送中',
  PUSHED: '已推送',
  FAILED: '推送失败',
  SKIPPED: '跳过推送',
};

const columns: TableColumnsType = [
  { title: '类型', key: 'alertType', width: 100 },
  { title: '设备', dataIndex: 'imei', width: 140, ellipsis: true },
  { title: '接收会员', dataIndex: 'memberId', width: 90 },
  { title: '告警时间', key: 'receivedAt', width: 170 },
  { title: '处理状态', key: 'handleStatus', width: 100 },
  { title: '推送状态', key: 'notifyStatus', width: 110 },
  { title: '已读', key: 'readStatus', width: 70 },
  { title: '操作', key: 'action', width: 120, fixed: 'right' },
];

function formatTime(value: null | number | undefined) {
  if (!value) return '—';
  const date = new Date(value);
  return Number.isNaN(date.getTime())
    ? '—'
    : date.toLocaleString('zh-CN', { hour12: false });
}

async function load() {
  loading.value = true;
  try {
    const data = await getGuardAlertPage({
      pageNo: query.pageNo,
      pageSize: query.pageSize,
      alertType: alertTypeFilter.value ?? undefined,
      handleStatus: handleStatusFilter.value ?? undefined,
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

function openDetail(row: GuardAlertApi.Alert) {
  detail.value = row;
  detailOpen.value = true;
}

function openHandle(row: GuardAlertApi.Alert) {
  handleTarget.value = row;
  handleForm.handleStatus =
    row.handleStatus === 'FALSE_ALARM' ? 'FALSE_ALARM' : 'CONFIRMED';
  handleForm.remark = row.handleRemark || '';
  handleOpen.value = true;
}

async function confirmHandle() {
  const target = handleTarget.value;
  if (!target?.id) return;
  handling.value = true;
  try {
    await handleGuardAlert(target.id, {
      handleStatus: handleForm.handleStatus as 'CONFIRMED' | 'FALSE_ALARM',
      remark: handleForm.remark || undefined,
    });
    message.success('处理完成');
    handleOpen.value = false;
    load();
  } catch {
    // 错误已由全局请求拦截器提示
  } finally {
    handling.value = false;
  }
}

onMounted(load);
</script>

<template>
  <Card title="守护告警管理">
    <div class="mb-4 flex items-center gap-3">
      <Select
        v-model:value="alertTypeFilter"
        allow-clear
        class="w-32"
        placeholder="告警类型"
        :options="[
          { label: '跌倒', value: 'FALL' },
          { label: '心跳异常', value: 'HEARTBEAT' },
          { label: '语音呼救', value: 'HELP' },
        ]"
        @change="handleSearch"
      />
      <Select
        v-model:value="handleStatusFilter"
        allow-clear
        class="w-32"
        placeholder="处理状态"
        :options="[
          { label: '未处理', value: 'UNHANDLED' },
          { label: '已确认', value: 'CONFIRMED' },
          { label: '误报', value: 'FALSE_ALARM' },
        ]"
        @change="handleSearch"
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
        <template v-if="column.key === 'alertType'">
          <Tag
            :color="
              ALERT_TYPE[record.alertType ?? 'default']?.color || 'default'
            "
          >
            {{
              ALERT_TYPE[record.alertType ?? 'default']?.text ||
              record.alertType
            }}
          </Tag>
        </template>
        <template v-else-if="column.key === 'receivedAt'">
          {{ formatTime(record.receivedAt) }}
        </template>
        <template v-else-if="column.key === 'handleStatus'">
          <Tag
            :color="
              HANDLE_STATUS[record.handleStatus ?? '']?.color || 'default'
            "
          >
            {{
              HANDLE_STATUS[record.handleStatus ?? '']?.text ||
              record.handleStatus
            }}
          </Tag>
        </template>
        <template v-else-if="column.key === 'notifyStatus'">
          {{
            NOTIFY_STATUS[record.notifyStatus ?? ''] ||
            record.notifyStatus ||
            '—'
          }}
        </template>
        <template v-else-if="column.key === 'readStatus'">
          {{ record.readStatus === 1 ? '已读' : '未读' }}
        </template>
        <template v-else-if="column.key === 'action'">
          <Button
            size="small"
            type="link"
            @click="openDetail(record as GuardAlertApi.Alert)"
          >
            详情
          </Button>
          <Button
            size="small"
            type="link"
            @click="openHandle(record as GuardAlertApi.Alert)"
          >
            处理
          </Button>
        </template>
      </template>
    </Table>

    <Drawer v-model:open="detailOpen" title="告警详情" width="440">
      <div v-if="detail">
        <Descriptions bordered :column="1" size="small">
          <DescriptionsItem label="告警类型">
            <Tag
              :color="
                ALERT_TYPE[detail.alertType ?? 'default']?.color || 'default'
              "
            >
              {{
                ALERT_TYPE[detail.alertType ?? 'default']?.text ||
                detail.alertType
              }}
            </Tag>
          </DescriptionsItem>
          <DescriptionsItem label="设备 IMEI">
            {{ detail.imei }}
          </DescriptionsItem>
          <DescriptionsItem label="设备 ID">
            {{ detail.deviceId }}
          </DescriptionsItem>
          <DescriptionsItem label="接收会员">
            {{ detail.memberId }}
          </DescriptionsItem>
          <DescriptionsItem label="告警时间">
            {{ formatTime(detail.receivedAt) }}
          </DescriptionsItem>
          <DescriptionsItem label="处理状态">
            {{
              HANDLE_STATUS[detail.handleStatus ?? '']?.text ||
              detail.handleStatus
            }}
            <template v-if="detail.handleTime">
              （{{ formatTime(detail.handleTime) }}）
            </template>
          </DescriptionsItem>
          <DescriptionsItem label="处理人">
            {{ detail.handlerId || '—' }}
          </DescriptionsItem>
          <DescriptionsItem label="处理备注">
            {{ detail.handleRemark || '—' }}
          </DescriptionsItem>
          <DescriptionsItem label="推送状态">
            {{
              NOTIFY_STATUS[detail.notifyStatus ?? ''] ||
              detail.notifyStatus ||
              '—'
            }}（微信订阅消息二期）
          </DescriptionsItem>
          <DescriptionsItem label="事件 ID">
            {{ detail.eventId }}
          </DescriptionsItem>
        </Descriptions>
        <div class="mt-3 text-xs text-gray-500">告警快照（触发帧属性）：</div>
        <pre
          class="mt-1 max-h-48 overflow-auto rounded bg-gray-50 p-2 text-xs"
          >{{ JSON.stringify(detail.alarm, null, 2) }}</pre>
      </div>
    </Drawer>

    <Modal
      v-model:open="handleOpen"
      :confirm-loading="handling"
      title="处理告警"
      @ok="confirmHandle"
    >
      <div v-if="handleTarget" class="mb-3">
        <Tag
          :color="
            ALERT_TYPE[handleTarget.alertType ?? 'default']?.color || 'default'
          "
        >
          {{
            ALERT_TYPE[handleTarget.alertType ?? 'default']?.text ||
            handleTarget.alertType
          }}
        </Tag>
        <span class="ml-2 text-sm text-gray-600">
          {{ handleTarget.imei }} · {{ formatTime(handleTarget.receivedAt) }}
        </span>
      </div>
      <Select
        v-model:value="handleForm.handleStatus"
        class="w-full"
        :options="[
          { label: '已确认（真实告警）', value: 'CONFIRMED' },
          { label: '误报', value: 'FALSE_ALARM' },
        ]"
      />
      <TextArea
        v-model:value="handleForm.remark"
        :maxlength="256"
        class="mt-3"
        placeholder="处理备注（可选，如：已电话确认老人平安）"
        :rows="3"
        show-count
      />
    </Modal>
  </Card>
</template>
