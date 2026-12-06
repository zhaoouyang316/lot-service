<script setup lang="ts">
import type { ThirdPartyConnection } from '#/api/iot/third-party';

import { computed, onBeforeUnmount, onMounted, ref } from 'vue';

import { Page } from '@vben/common-ui';

import {
  Alert,
  Button,
  Form,
  FormItem,
  Input,
  message,
  Modal,
  Popconfirm,
  Select,
  Space,
  Table,
  Tag,
} from 'antdv-next';

import {
  deleteConnection,
  listConnections,
  saveConnection,
  testConnection,
} from '#/api/iot/third-party';
defineOptions({ name: 'IotThirdPartyConnection' });
const rows = ref<ThirdPartyConnection[]>([]);
const keyword = ref('');
const loading = ref(false);
const open = ref(false);
const saving = ref(false);
type ProbeResult = {
  type: 'error' | 'info' | 'success';
  message: string;
  description: string;
};
const probingIds = ref<Record<string, boolean>>({});
const probeResults = ref<Record<string, ProbeResult>>({});
const latestProbe = ref<ProbeResult>();
const blank = (): ThirdPartyConnection => ({
  name: '',
  adapterType: 'zhongwuyun',
  brokerUri: '',
  username: '',
  password: '',
  callbackSecret: '',
  deviceIds: '',
  status: 0,
  remark: '',
});
const form = ref<ThirdPartyConnection>(blank());
// 及时优（jsy）：HTTP 回调通道，字段语义与中物云 MQTT 不同（平台地址/appKey/appSecret/回调验签密钥）
const isJsy = computed(() => form.value.adapterType === 'jsy');
const columns = [
  { title: '连接名称', dataIndex: 'name', key: 'name' },
  { title: '供应商', dataIndex: 'adapterType', key: 'adapterType' },
  { title: '连接地址', dataIndex: 'brokerUri', key: 'brokerUri' },
  { title: '绑定产品', dataIndex: 'productName', key: 'productName' },
  { title: '启用状态', key: 'status' },
  { title: '连接状态', dataIndex: 'connectionState', key: 'connectionState' },
  { title: '连接测试', key: 'testResult', width: 180 },
  {
    title: '最后入队时间',
    dataIndex: 'lastMessageTime',
    key: 'lastMessageTime',
  },
  { title: '错误摘要', dataIndex: 'error', key: 'error' },
  { title: '操作', key: 'action', width: 300 },
];
async function load() {
  loading.value = true;
  try {
    rows.value = await listConnections(keyword.value);
  } finally {
    loading.value = false;
  }
}
function edit(row?: ThirdPartyConnection) {
  form.value = row ? { ...row, password: '', callbackSecret: '' } : blank();
  open.value = true;
}
function onAdapterChange() {
  // 切换供应商后地址与凭据语义不同，清空避免误提交旧协议配置
  form.value.brokerUri = '';
  form.value.username = '';
  form.value.password = '';
  form.value.callbackSecret = '';
}
function cancelEdit() {
  form.value.password = '';
  form.value.callbackSecret = '';
}
async function save() {
  const jsy = form.value.adapterType === 'jsy';
  if (
    !form.value.name.trim() ||
    !form.value.brokerUri.trim() ||
    !form.value.deviceIds.trim() ||
    (!form.value.id && !form.value.password) ||
    (jsy && !form.value.id && !form.value.callbackSecret)
  ) {
    message.warning(
      jsy
        ? '请填写连接名称、平台地址、设备范围及新增连接的 appSecret、回调验签密钥'
        : '请填写连接名称、MQTT 地址、设备范围及新增连接密码',
    );
    return;
  }
  saving.value = true;
  try {
    await saveConnection(form.value);
    form.value.password = '';
    form.value.callbackSecret = '';
    open.value = false;
    message.success(
      jsy
        ? '已保存，供应商回调推送后即接收数据'
        : '已保存，采集器将在数秒内更新',
    );
    await load();
  } finally {
    saving.value = false;
  }
}
async function probe(row: ThirdPartyConnection) {
  if (row.id == null) return;
  const key = String(row.id);
  if (probingIds.value[key]) return;
  const showResult = (result: ProbeResult) => {
    probeResults.value[key] = result;
    latestProbe.value = result;
  };
  probingIds.value[key] = true;
  showResult({
    type: 'info',
    message: `${row.name}：正在测试连接`,
    description: '正在连接 MQTT 服务，请稍候，最长等待约15秒。',
  });
  try {
    const success = await testConnection(row.id);
    if (success !== true) throw new Error('服务端未确认连接成功，请重试。');
    showResult({
      type: 'success',
      message: `${row.name}：连接测试成功`,
      description: `测试时间：${new Date().toLocaleTimeString()}。MQTT 地址、账号验证通过；本次仅连接并断开，不代表设备在线或正在采集。`,
    });
  } catch (error) {
    const detail = error as {
      code?: string;
      message?: string;
      msg?: string;
      data?: { msg?: string };
      response?: { data?: { msg?: string } };
    };
    const reason =
      detail.code === 'ECONNABORTED' || detail.code === 'ETIMEDOUT'
        ? '连接测试超时，请检查 MQTT 地址、网络及账号配置。'
        : detail.response?.data?.msg ||
          detail.data?.msg ||
          detail.msg ||
          detail.message ||
          '测试失败，请检查服务是否已更新及网络连接。';
    showResult({
      type: 'error',
      message: `${row.name}：连接测试失败`,
      description: reason,
    });
  } finally {
    probingIds.value[key] = false;
  }
}
async function remove(row: ThirdPartyConnection) {
  await deleteConnection(row.id!);
  message.success('已删除');
  await load();
}
async function toggle(row: ThirdPartyConnection) {
  await saveConnection({
    ...row,
    password: '',
    status: row.status === 0 ? 1 : 0,
  });
  await load();
}
let timer: ReturnType<typeof setInterval> | undefined;
onMounted(() => {
  void load();
  timer = setInterval(() => {
    if (!open.value && !loading.value) void load();
  }, 10_000);
});
onBeforeUnmount(() => clearInterval(timer));
</script>
<template>
  <Page
    title="三方设备连接"
    description="配置供应商连接，在产品中绑定并发布后自动接收设备推送。"
  >
    <Alert
      class="mb-4"
      type="info"
      show-icon
      message="支持中物云（MQTT 订阅采集）与及时优（HTTP 回调接收）。一个连接绑定一个产品；仅接收允许设备号，不会自动开始检测。"
    />
    <Alert
      v-if="latestProbe"
      class="mb-4"
      :type="latestProbe.type"
      :message="latestProbe.message"
      :description="latestProbe.description"
      show-icon
    />
    <Space class="mb-4">
      <Input
        v-model:value="keyword"
        placeholder="搜索连接名称"
        @press-enter="load"
      />
      <Button @click="load">查询</Button>
      <Button
        v-access:code="['iot:third-party-connection:create']"
        type="primary"
        @click="edit()"
      >
        新增连接
      </Button>
    </Space>
    <Table
      :columns="columns"
      :data-source="rows"
      :loading="loading"
      row-key="id"
      :scroll="{ x: 1200 }"
    >
      <template #bodyCell="{ column, record }">
        <template v-if="column.key === 'status'">
          <Tag :color="record.status === 0 ? 'green' : 'default'">
            {{ record.status === 0 ? '启用' : '停用' }}
          </Tag>
        </template>
        <template v-else-if="column.key === 'testResult'">
          <span v-if="record.adapterType === 'jsy'">不适用（回调）</span>
          <Tag
            v-else-if="probeResults[String(record.id)]"
            :color="
              probeResults[String(record.id)]?.type === 'success'
                ? 'green'
                : probeResults[String(record.id)]?.type === 'error'
                  ? 'red'
                  : 'blue'
            "
          >
            {{
              probeResults[String(record.id)]?.type === 'success'
                ? '测试成功'
                : probeResults[String(record.id)]?.type === 'error'
                  ? '测试失败'
                  : '测试中…'
            }}
          </Tag>
          <span v-else>未测试</span>
        </template>
        <template v-else-if="column.key === 'action'">
          <Space>
            <Button
              v-if="record.adapterType !== 'jsy'"
              v-access:code="['iot:third-party-connection:update']"
              type="link"
              size="small"
              :loading="probingIds[String(record.id)]"
              :disabled="probingIds[String(record.id)]"
              @click="probe(record)"
            >
              {{ probingIds[String(record.id)] ? '测试中' : '测试连接' }}
            </Button>
            <Button
              v-access:code="['iot:third-party-connection:update']"
              type="link"
              size="small"
              @click="edit(record)"
            >
              编辑
            </Button>
            <Button
              v-access:code="['iot:third-party-connection:update']"
              type="link"
              size="small"
              @click="toggle(record)"
            >
              {{ record.status === 0 ? '停用' : '启用' }}
            </Button>
            <Popconfirm
              title="确认删除连接？已绑定产品的连接不能删除。"
              @confirm="remove(record)"
            >
              <Button
                v-access:code="['iot:third-party-connection:delete']"
                type="link"
                size="small"
                danger
              >
                删除
              </Button>
            </Popconfirm>
          </Space>
        </template>
      </template>
    </Table>
    <Modal
      v-model:open="open"
      :title="form.id ? '编辑三方连接' : '新增三方连接'"
      :confirm-loading="saving"
      @ok="save"
      @cancel="cancelEdit"
      :width="620"
    >
      <Form layout="vertical">
        <FormItem label="连接名称" required>
          <Input v-model:value="form.name" :maxlength="100" />
        </FormItem>
        <FormItem label="供应商适配器" required>
          <Select
            v-model:value="form.adapterType"
            :options="[
              { label: '中物云', value: 'zhongwuyun' },
              { label: '及时优', value: 'jsy' },
            ]"
            @change="onAdapterChange"
          />
        </FormItem>
        <FormItem :label="isJsy ? '平台地址' : 'MQTT 地址'" required>
          <Input
            v-model:value="form.brokerUri"
            :placeholder="
              isJsy
                ? 'https://平台主机/路径（回调 baseUrl）'
                : 'tcp://主机:1883 或 ssl://主机:8883'
            "
          />
        </FormItem>
        <FormItem :label="isJsy ? 'appKey' : '用户名'">
          <Input v-model:value="form.username" autocomplete="off" />
        </FormItem>
        <FormItem :label="isJsy ? 'appSecret' : '密码'" :required="!form.id">
          <Input
            v-model:value="form.password"
            type="password"
            autocomplete="new-password"
            :placeholder="
              form.id
                ? '留空保留原密钥，后台不回显'
                : isJsy
                  ? '请输入 appSecret'
                  : '请输入密码'
            "
          />
        </FormItem>
        <FormItem
          v-if="isJsy"
          label="回调验签密钥"
          :required="!form.id"
          help="用于及时优回调 HMAC_SHA256 验签；加密存储，后台不回显。"
        >
          <Input
            v-model:value="form.callbackSecret"
            type="password"
            autocomplete="new-password"
            :placeholder="
              form.id ? '留空保留原密钥，后台不回显' : '请输入回调验签密钥'
            "
          />
        </FormItem>
        <FormItem
          label="允许接入的设备号"
          required
          help="逗号或换行分隔，最多100台；仅接收这些设备号的数据，不使用全量通配符。"
        >
          <Input.TextArea v-model:value="form.deviceIds" :rows="3" />
        </FormItem>
        <FormItem label="启用状态">
          <Select
            v-model:value="form.status"
            :options="[
              { label: '启用', value: 0 },
              { label: '停用', value: 1 },
            ]"
          />
        </FormItem>
        <FormItem label="备注">
          <Input v-model:value="form.remark" :maxlength="500" />
        </FormItem>
      </Form>
    </Modal>
  </Page>
</template>
