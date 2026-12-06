<script lang="ts" setup>
import type { PageParam } from '@vben/request';

import type { YunfanProperty, YunfanPropertyGroup } from './data';

import type { VxeTableGridOptions } from '#/adapter/vxe-table';
import type { IotYunfanApi } from '#/api/iot/yunfan';

import { computed, onMounted, onUnmounted, ref } from 'vue';
import { useRoute, useRouter } from 'vue-router';

import { Page, useVbenModal } from '@vben/common-ui';
import { parseId } from '@vben/utils';

import {
  Button,
  Card,
  Descriptions,
  DescriptionsItem,
  message,
  Space,
  TabPane,
  Tabs,
  Tag,
} from 'antdv-next';

import { useVbenVxeGrid } from '#/adapter/vxe-table';
import {
  getYunfanCommand,
  getYunfanCommandPage,
  getYunfanDevice,
  getYunfanEventLogPage,
} from '#/api/iot/yunfan';

import {
  COMMAND_STATUS_TEXT,
  COMMAND_TERMINAL_STATUSES,
  EVENT_TYPE_TEXT,
  formatPropertyValue,
  GROUP_LABEL,
  useCommandGridColumns,
  useEventGridColumns,
  YUNFAN_PROPERTIES,
} from './data';
import GetForm from './modules/get-form.vue';
import SetForm from './modules/set-form.vue';

/**
 * 云帆设备维护页（隐藏路由 IotYunfanDeviceMaintenance，component iot/yunfan/device/maintenance/index）。
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone。
 * 由设备列表/标准设备列表「维护」按钮带 deviceId 进入；命令为 MQTT 下行 get/set，
 * 下发返回命令主键后定向轮询终态（每 2s 至 30s），get 成功解析 response（params JSON）入属性快照；
 * 在线态每 10s 重查（派生自 device.state），离线时命令按钮禁用、上线自动解禁。
 */
const route = useRoute();
const router = useRouter();

/** 当前维护设备（进入时按 deviceId 加载） */
const device = ref<IotYunfanApi.Device>();

/** 属性快照（最近一次成功 get 的 params 合并；值均为字符串） */
const snapshot = ref<Record<string, any>>({});
const snapshotTime = ref<Date>();

const [GetFormModal, getFormModalApi] = useVbenModal({
  connectedComponent: GetForm,
  destroyOnClose: true,
});
const [SetFormModal, setFormModalApi] = useVbenModal({
  connectedComponent: SetForm,
  destroyOnClose: true,
});

/** 命令定向轮询定时器（下发后刷命令日志直至终态/超时） */
let commandPollTimer: ReturnType<typeof setTimeout> | undefined;
/** 在线态轮询定时器 */
let onlinePollTimer: ReturnType<typeof setInterval> | undefined;
/** 事件日志自动刷新定时器（10s，联调观察跳变落库） */
let eventPollTimer: ReturnType<typeof setInterval> | undefined;

onUnmounted(() => {
  if (commandPollTimer) {
    clearTimeout(commandPollTimer);
  }
  if (onlinePollTimer) {
    clearInterval(onlinePollTimer);
  }
  if (eventPollTimer) {
    clearInterval(eventPollTimer);
  }
});

/** 命令状态色映射（云帆终态 SUCCESS/FAIL/TIMEOUT） */
const commandStatusColor: Record<string, string> = {
  PENDING: 'default',
  SENT: 'processing',
  SUCCESS: 'success',
  FAIL: 'error',
  TIMEOUT: 'warning',
};

/** 属性分组（监测/配置/信息），用于快照分区展示 */
const propertyGroups = computed(() =>
  (['monitor', 'config', 'info'] as YunfanPropertyGroup[]).map((key) => ({
    key,
    label: GROUP_LABEL[key],
    items: YUNFAN_PROPERTIES.filter((p) => p.group === key) as YunfanProperty[],
  })),
);

/** 设备状态展示（0 未激活 / 1 在线 / 2 离线） */
const stateText: Record<number, string> = { 0: '未激活', 1: '在线', 2: '离线' };
const stateColor: Record<number, string> = {
  0: 'default',
  1: 'success',
  2: 'error',
};

// ---------- 事件日志 ----------

/** 事件类型色映射（跌倒红/呼救橙/驻留蓝） */
const eventTypeColor: Record<string, string> = {
  FALL: 'error',
  HELP: 'warning',
  RESIDENT: 'processing',
};

const [EventGrid, eventGridApi] = useVbenVxeGrid({
  gridOptions: {
    columns: useEventGridColumns(),
    height: 300,
    keepSource: true,
    pagerConfig: {
      pageSize: 10,
    },
    proxyConfig: {
      ajax: {
        query: async ({
          page,
        }: {
          page: { currentPage: number; pageSize: number };
        }) => {
          return await getYunfanEventLogPage({
            pageNo: page.currentPage,
            pageSize: page.pageSize,
            deviceId: device.value?.id,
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
  } as VxeTableGridOptions<IotYunfanApi.EventLog>,
});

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
          return await getYunfanCommandPage({
            pageNo: page.currentPage,
            pageSize: page.pageSize,
            deviceId: device.value?.id,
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
  } as VxeTableGridOptions<IotYunfanApi.CommandLog>,
});

/** 解析 get 响应原文（params JSON 字符串）合并入快照 */
function applySnapshot(responseJson: string) {
  try {
    const params = JSON.parse(responseJson);
    if (params && typeof params === 'object') {
      snapshot.value = { ...snapshot.value, ...params };
      snapshotTime.value = new Date();
    }
  } catch {
    message.warning('响应解析失败，请查看命令日志原文');
  }
}

/** 命令下发后的定向轮询：每 2s 查单条命令，终态停止（最多 30s） */
function pollCommand(id: number, type: 'get' | 'set') {
  if (commandPollTimer) {
    clearTimeout(commandPollTimer);
  }
  let elapsed = 0;
  const tick = async () => {
    elapsed += 2000;
    try {
      const log = await getYunfanCommand(id);
      commandGridApi.query();
      if (log && COMMAND_TERMINAL_STATUSES.has(log.status ?? '')) {
        if (log.status === 'SUCCESS') {
          if (type === 'get' && log.response) {
            applySnapshot(log.response);
          }
          message.success(
            type === 'get' ? '属性读取成功，快照已更新' : '属性设置成功',
          );
        } else if (log.status === 'FAIL') {
          message.error(`命令失败：${log.errorMsg || '设备响应异常'}`);
        } else {
          message.warning('命令超时：设备未应答（可能离线）');
        }
        return;
      }
    } catch {
      // 忽略单次轮询失败（如后端重启中），下个周期重试
    }
    if (elapsed < 30_000) {
      commandPollTimer = setTimeout(tick, 2000);
    } else {
      message.warning('命令结果轮询超时，请稍后在「命令日志」页签查看');
    }
  };
  commandPollTimer = setTimeout(tick, 2000);
}

/** 命令下发通用提示（返回命令主键，启动定向轮询） */
function commandIssued(id: number, type: 'get' | 'set') {
  message.info(`命令已下发（日志 #${id}），正在轮询设备应答…`);
  commandGridApi.query();
  pollCommand(id, type);
}

function openGetForm() {
  getFormModalApi.setData(device.value?.id).open();
}

function openSetForm() {
  setFormModalApi.setData(device.value?.id).open();
}

/** 返回云帆设备列表 */
function goBack() {
  router.push({ name: 'IotYunfanDevice' });
}

/** 重查设备在线态：断连/重连后命令按钮解禁自动跟随 */
async function refreshDevice() {
  if (!device.value?.id) {
    return;
  }
  try {
    const fresh = await getYunfanDevice(device.value.id);
    if (fresh && fresh.online !== device.value.online) {
      const wasOffline = !device.value.online;
      device.value = fresh;
      message.info(
        `「${fresh.deviceName}」${wasOffline ? '已上线' : '已离线'}`,
      );
    }
  } catch {
    // 忽略单次轮询失败，下个周期重试
  }
}

/** 进入时带 deviceId（设备列表「维护」按钮跳转）：加载该设备 */
async function locateFromQuery() {
  const { deviceId } = route.query;
  if (!deviceId) {
    return;
  }
  try {
    device.value = await getYunfanDevice(parseId(deviceId)!);
    commandGridApi.query();
  } catch {
    message.error('设备不存在或加载失败');
  }
}

onMounted(() => {
  locateFromQuery();
  onlinePollTimer = setInterval(refreshDevice, 10_000);
  // 事件日志 10s 自动刷新（联调观察 FALL/HELP/RESIDENT 跳变落库）
  eventPollTimer = setInterval(() => eventGridApi.query(), 10_000);
});
</script>

<template>
  <Page>
    <GetFormModal @success="(id: number) => commandIssued(id, 'get')" />
    <SetFormModal @success="(id: number) => commandIssued(id, 'set')" />

    <Card
      v-if="device"
      :title="`设备维护：${device.deviceName}（IMEI ${device.imei}）`"
    >
      <template #extra>
        <Space wrap>
          <Tag v-if="!device.online" color="default">
            离线 · 命令按钮禁用，设备上线后自动解禁
          </Tag>
          <Button
            size="small"
            type="primary"
            :disabled="!device.online"
            @click="openGetForm"
          >
            读取属性
          </Button>
          <Button size="small" :disabled="!device.online" @click="openSetForm">
            设置属性
          </Button>
          <Button size="small" @click="goBack">返回列表</Button>
        </Space>
      </template>

      <Tabs>
        <TabPane key="info" tab="设备信息">
          <Descriptions :column="3" bordered size="small">
            <DescriptionsItem label="设备 IMEI">
              {{ device.imei }}
            </DescriptionsItem>
            <DescriptionsItem label="设备名称">
              {{ device.deviceName }}
            </DescriptionsItem>
            <DescriptionsItem label="备注昵称">
              {{ device.nickname || '-' }}
            </DescriptionsItem>
            <DescriptionsItem label="在线状态">
              <Tag :color="stateColor[device.state ?? 0] || 'default'">
                {{ stateText[device.state ?? 0] || '未知' }}
              </Tag>
            </DescriptionsItem>
            <DescriptionsItem label="产品 Key">
              {{ device.productKey || '-' }}
            </DescriptionsItem>
            <DescriptionsItem label="设备序列号">
              {{ device.serialNumber || '-' }}
            </DescriptionsItem>
            <DescriptionsItem label="最后上线">
              {{
                device.onlineTime
                  ? new Date(device.onlineTime).toLocaleString()
                  : '-'
              }}
            </DescriptionsItem>
            <DescriptionsItem label="创建时间">
              {{
                device.createTime
                  ? new Date(device.createTime).toLocaleString()
                  : '-'
              }}
            </DescriptionsItem>
          </Descriptions>
        </TabPane>

        <TabPane key="snapshot" tab="属性快照">
          <div class="mb-2 text-xs text-gray-500">
            {{
              snapshotTime
                ? `快照更新于 ${snapshotTime.toLocaleString()}（来自最近一次成功的读取命令）`
                : '尚未读取属性，点击右上角「读取属性」下发 get 命令获取设备实时值'
            }}
          </div>
          <template v-for="group in propertyGroups" :key="group.key">
            <div class="mb-2 mt-3 font-medium">{{ group.label }}</div>
            <Descriptions :column="3" bordered size="small">
              <DescriptionsItem
                v-for="prop in group.items"
                :key="prop.identifier"
                :label="prop.name"
              >
                {{
                  snapshot[prop.identifier] === undefined
                    ? '未读取'
                    : formatPropertyValue(
                        prop.identifier,
                        snapshot[prop.identifier],
                      )
                }}
              </DescriptionsItem>
            </Descriptions>
          </template>
        </TabPane>

        <TabPane key="command" tab="命令日志">
          <CommandGrid table-title="命令日志">
            <template #commandType="{ row }">
              <Tag :color="row.commandType === 'set' ? 'blue' : 'green'">
                {{ row.commandType === 'set' ? '设置' : '读取' }}
              </Tag>
            </template>
            <template #commandStatus="{ row }">
              <Tag :color="commandStatusColor[row.status ?? ''] || 'default'">
                {{ COMMAND_STATUS_TEXT[row.status ?? ''] || row.status }}
              </Tag>
            </template>
            <template #response="{ row }">
              <span class="text-xs">{{ row.response || '-' }}</span>
            </template>
          </CommandGrid>
        </TabPane>

        <TabPane key="event" tab="事件日志">
          <div class="mb-2 text-xs text-gray-500">
            设备推送含动作（跌倒/呼救/静止驻留跳变）时自动落库并在此展示（每 10s
            自动刷新）
          </div>
          <EventGrid table-title="动作事件日志">
            <template #eventType="{ row }">
              <Tag :color="eventTypeColor[row.eventType ?? ''] || 'default'">
                {{ EVENT_TYPE_TEXT[row.eventType ?? ''] || row.eventType }}
              </Tag>
            </template>
            <template #eventPrev="{ row }">
              <span class="text-xs">{{ row.prevValue ?? '首次' }}</span>
            </template>
            <template #eventParams="{ row }">
              <span class="text-xs">{{ row.params || '-' }}</span>
            </template>
          </EventGrid>
        </TabPane>
      </Tabs>
    </Card>

    <Card v-else>
      <div class="py-8 text-center text-gray-500">
        未指定设备或设备加载失败，请从设备列表「维护」按钮进入。
        <Button type="link" @click="goBack">返回云帆设备列表</Button>
      </div>
    </Card>
  </Page>
</template>
