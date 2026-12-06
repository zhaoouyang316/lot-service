<script lang="ts" setup>
import type { TableColumnsType } from 'ant-design-vue';

import type { GuardHubImApi } from '#/api/guard/hub-im';
import type { IotDeviceApi } from '#/api/iot/device/device';

import { onMounted, reactive, ref } from 'vue';
import { useRouter } from 'vue-router';

import { DICT_TYPE } from '@vben/constants';

import {
  Button,
  Card,
  Descriptions,
  DescriptionsItem,
  Empty,
  Input,
  Table,
  Tag,
} from 'ant-design-vue';

import { getHubImOverview } from '#/api/guard/hub-im';
import { getDevicePage } from '#/api/iot/device/device';
import { getUser } from '#/api/member/user';
import { DictTag } from '#/components/dict-tag';

/**
 * 中控设备管理页（14 设计 §5 第二步）：设备 / 影子会员 / 绑定家属 / 守护对象总览。
 * 设备列表来自 IoT（/iot/device/page），选中主控设备后调 guard 只读聚合
 * （/guard/hub-im/overview：hub 身份 + subjects + 绑定家属 + 影子会员只查不建）；
 * 「去模拟运维」携带 deviceName 跳模拟运维页（该页自动预填并连接）。
 */
const router = useRouter();

// ---------- 设备选择（IoT 分页） ----------
const deviceKeyword = ref('');
const manualDeviceName = ref('');
const deviceRows = ref<IotDeviceApi.Device[]>([]);
const deviceTotal = ref(0);
const deviceLoading = ref(false);
const deviceQuery = reactive({ pageNo: 1, pageSize: 10 });

// ---------- 中控总览 ----------
const selectedDeviceName = ref('');
const overview = ref<GuardHubImApi.OverviewResp | null>(null);
const overviewLoading = ref(false);
/** 家属昵称缓存（String(memberId) -> 展示名；guard 只回 memberId，昵称走 member 模块懒查） */
const memberNames = ref<Record<string, string>>({});

const deviceColumns: TableColumnsType = [
  { title: '设备名', dataIndex: 'deviceName', ellipsis: true },
  { title: '备注', dataIndex: 'nickname', ellipsis: true },
  { title: '产品', dataIndex: 'productName', ellipsis: true },
  { title: '状态', dataIndex: 'state', width: 90 },
  { title: '操作', key: 'action', width: 110 },
];

const subjectColumns: TableColumnsType = [
  { title: '守护对象编号', dataIndex: 'subjectId', ellipsis: true },
  { title: '名称', dataIndex: 'name', ellipsis: true },
];

const memberColumns: TableColumnsType = [
  { title: '会员编号', dataIndex: 'memberId', width: 150 },
  { title: '昵称', key: 'nickname', width: 150, ellipsis: true },
  { title: '绑定时间', key: 'bindTime', width: 170 },
];

async function loadDevices() {
  deviceLoading.value = true;
  try {
    const data = await getDevicePage({
      pageNo: deviceQuery.pageNo,
      pageSize: deviceQuery.pageSize,
      deviceName: deviceKeyword.value.trim() || undefined,
    });
    deviceRows.value = data?.list || [];
    deviceTotal.value = data?.total || 0;
  } catch {
    // 错误已由全局请求拦截器提示
  } finally {
    deviceLoading.value = false;
  }
}

function handleSearch() {
  deviceQuery.pageNo = 1;
  loadDevices();
}

function handleTableChange(pagination: {
  current?: number;
  pageSize?: number;
}) {
  deviceQuery.pageNo = pagination.current || 1;
  deviceQuery.pageSize = pagination.pageSize || 10;
  loadDevices();
}

/** 设备行「查看总览」与顶栏手输设备名共用入口（hub 解析即身份校验：401 未建档 / 403 非主控） */
async function loadOverview(deviceName: string) {
  const dn = deviceName.trim();
  if (!dn) return;
  selectedDeviceName.value = dn;
  overviewLoading.value = true;
  try {
    overview.value = await getHubImOverview(dn);
    await loadMemberNames();
  } catch {
    overview.value = null;
    // 错误已由全局请求拦截器提示（非主控设备/未建档会收到明确错误）
  } finally {
    overviewLoading.value = false;
  }
}

/** 家属昵称懒查：逐个 getUser（失败显示 -，不阻断总览渲染） */
async function loadMemberNames() {
  const rows = overview.value?.boundMembers ?? [];
  const cache: Record<string, string> = {};
  await Promise.all(
    rows.map(async (row) => {
      const key = String(row.memberId);
      try {
        const user = await getUser(row.memberId as number);
        cache[key] = user?.nickname || user?.mobile || `会员 ${key}`;
      } catch {
        cache[key] = '-';
      }
    }),
  );
  memberNames.value = cache;
}

function formatTime(value: null | number | string | undefined) {
  if (value === null || value === undefined || value === '') return '-';
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? String(value) : date.toLocaleString();
}

function goSimulate() {
  if (!selectedDeviceName.value) return;
  router.push({
    path: '/guard/hub-im',
    query: { deviceName: selectedDeviceName.value },
  });
}

onMounted(() => {
  loadDevices();
});
</script>

<template>
  <div class="p-4">
    <Card class="mb-4" title="设备选择">
      <div class="mb-3 flex flex-wrap items-center gap-2">
        <Input
          v-model:value="deviceKeyword"
          allow-clear
          class="w-64"
          placeholder="按设备名搜索（XXSH 序列号）"
          @press-enter="handleSearch"
        />
        <Button :loading="deviceLoading" @click="handleSearch">搜索</Button>
        <span class="mx-2 text-gray-400">或</span>
        <Input
          v-model:value="manualDeviceName"
          allow-clear
          class="w-64"
          placeholder="直接输入中控设备名查总览"
          @press-enter="loadOverview(manualDeviceName)"
        />
        <Button type="primary" @click="loadOverview(manualDeviceName)">
          查询总览
        </Button>
      </div>
      <Table
        :columns="deviceColumns"
        :data-source="deviceRows"
        :loading="deviceLoading"
        :pagination="{
          current: deviceQuery.pageNo,
          pageSize: deviceQuery.pageSize,
          total: deviceTotal,
          showSizeChanger: true,
          showTotal: (total: number) => `共 ${total} 台`,
        }"
        row-key="deviceName"
        size="small"
        @change="handleTableChange"
      >
        <template #bodyCell="{ column, record }">
          <template v-if="column.dataIndex === 'nickname'">
            {{ record.nickname || '-' }}
          </template>
          <template v-else-if="column.dataIndex === 'productName'">
            {{ record.productName || '-' }}
          </template>
          <template v-else-if="column.dataIndex === 'state'">
            <DictTag :type="DICT_TYPE.IOT_DEVICE_STATE" :value="record.state" />
          </template>
          <template v-else-if="column.key === 'action'">
            <Button
              size="small"
              type="link"
              @click="loadOverview(record.deviceName)"
            >
              查看总览
            </Button>
          </template>
        </template>
      </Table>
    </Card>

    <Card title="中控总览">
      <template #extra>
        <Button
          :disabled="!selectedDeviceName"
          type="primary"
          @click="goSimulate"
        >
          去模拟运维（收留言 / 发家书）
        </Button>
      </template>
      <Empty
        v-if="!overview"
        description="从上方设备列表选择主控设备，或输入中控设备名（XXSH）查询"
      />
      <template v-else>
        <Descriptions bordered :column="2" size="small" class="mb-4">
          <DescriptionsItem label="设备名">
            {{ overview.deviceName }}
          </DescriptionsItem>
          <DescriptionsItem label="设备 ID">
            {{ overview.hubDeviceId }}
          </DescriptionsItem>
          <DescriptionsItem label="租户">
            {{ overview.tenantId }}
          </DescriptionsItem>
          <DescriptionsItem label="IM 通道">
            <Tag v-if="overview.imEnabled" color="green">已启用</Tag>
            <Tag v-else color="orange">
              未启用（guard.device.im-service-key 未配置）
            </Tag>
          </DescriptionsItem>
          <DescriptionsItem label="影子会员" :span="2">
            <template v-if="overview.shadowMember">
              {{ overview.shadowMember.nickname }}（memberId={{
                overview.shadowMember.memberId
              }}，{{ overview.shadowMember.mobile }}）
            </template>
            <template v-else>
              未建档 —— 影子会在家属绑定该设备或中控首次换 token 时自动创建
            </template>
          </DescriptionsItem>
        </Descriptions>

        <div class="grid gap-4 lg:grid-cols-2">
          <Card size="small" title="守护对象" type="inner">
            <Table
              :columns="subjectColumns"
              :data-source="overview.subjects"
              :pagination="false"
              row-key="subjectId"
              size="small"
            >
              <template #bodyCell="{ column, record }">
                <template v-if="column.dataIndex === 'name'">
                  {{ record.name || '-' }}
                </template>
              </template>
            </Table>
          </Card>
          <Card size="small" title="绑定家属" type="inner">
            <Table
              :columns="memberColumns"
              :data-source="overview.boundMembers"
              :pagination="false"
              row-key="memberId"
              size="small"
            >
              <template #bodyCell="{ column, record }">
                <template v-if="column.key === 'nickname'">
                  {{ memberNames[String(record.memberId)] ?? '…' }}
                </template>
                <template v-else-if="column.key === 'bindTime'">
                  {{ formatTime(record.bindTime) }}
                </template>
              </template>
            </Table>
          </Card>
        </div>
        <div class="mt-3 text-xs text-gray-400">
          绑定家属 =
          绑定了该中控设备的小程序会员（guard_user_device）；会话收发请前往
          「模拟运维」—— 以设备身份连 WS
          收家属留言、发文字/语音家书，全链路与真实 Android 中控一致。
        </div>
      </template>
    </Card>
  </div>
</template>
