<script lang="ts" setup>
import type { GuardDeviceApi } from '#/api/guard/device';

import { computed, onMounted, reactive, ref } from 'vue';

import {
  App,
  AutoComplete,
  Button,
  Empty,
  Input,
  InputNumber,
  Modal,
  Popconfirm,
  Select,
  Table,
  Tag,
} from 'antdv-next';

import {
  assignDevice,
  createMemberSubject,
  getMemberGuard,
  getSubjectDevices,
  renameSubject,
  searchGuardDevices,
  unassignDevice,
  updateSubjectHub,
} from '#/api/guard/device';

defineOptions({ name: 'MemberGuardList' });

/** 会员守护区块：守护对象切换/创建/重命名/改主控 + 主控下设备分页 + 行内绑定/解绑 */
const props = defineProps<{
  userId: number;
}>();

/** antdv-next 全局静态 message 的懒加载 holder 存在时序缺陷：instance 填充后 wrapAPI 的
 * holderRef 仍为空，直调/微任务均触发 "notice in render" 告警且消息不弹（fakeResult 吞掉）。
 * 改用 App.useApp() 的 holder 版 message（app.vue 根部 <App> 挂载的真实 holder，本组件在
 * RouterView 内必然处于其 context）；setTimeout 宏任务再作渲染周期隔离双保险。 */
const { message } = App.useApp();

function toast(type: 'success' | 'warning', content: string) {
  setTimeout(() => {
    if (type === 'warning') message.warning(content);
    else message.success(content);
  });
}

const loading = ref(false);
const roleLabels: Record<string, string> = {
  MEMBER: '成员',
  OWNER: '拥有者',
  VIEWER: '查看者',
};
const stateLabels: Record<number, string> = {
  0: '未激活',
  1: '在线',
  2: '离线',
};

/** 守护对象列表（member-guard 视图） */
const subjects = ref<GuardDeviceApi.SubjectGuard[]>([]);
const activeSubjectId = ref<string>();
const activeSubject = computed(() =>
  subjects.value.find((s) => s.subjectId === activeSubjectId.value),
);
const subjectOptions = computed(() =>
  subjects.value.map((s) => ({
    label: s.owner
      ? `${s.subjectName}（本人创建）`
      : `${s.subjectName}${s.role ? ` · ${roleLabels[s.role] ?? s.role}` : ''}`,
    value: s.subjectId,
  })),
);

/** 主控下设备分页（guard 侧内存分页） */
const devices = ref<GuardDeviceApi.HubDevice[]>([]);
const deviceTotal = ref(0);
const deviceLoading = ref(false);
const deviceQuery = reactive({ pageNo: 1, pageSize: 10 });

async function loadSubjects(selectSubjectId?: string) {
  loading.value = true;
  try {
    const data = await getMemberGuard(props.userId);
    subjects.value = data?.list || [];
    const target = selectSubjectId || activeSubjectId.value;
    activeSubjectId.value = subjects.value.some((s) => s.subjectId === target)
      ? target
      : subjects.value[0]?.subjectId;
    deviceQuery.pageNo = 1;
    await loadDevices();
  } catch {
    // 错误已由全局请求拦截器提示
  } finally {
    loading.value = false;
  }
}

async function loadDevices() {
  if (!activeSubjectId.value) {
    devices.value = [];
    deviceTotal.value = 0;
    return;
  }
  deviceLoading.value = true;
  try {
    const data = await getSubjectDevices({
      subjectId: activeSubjectId.value,
      pageNo: deviceQuery.pageNo,
      pageSize: deviceQuery.pageSize,
    });
    devices.value = data?.list || [];
    deviceTotal.value = data?.total || 0;
  } catch {
    // 错误已由全局请求拦截器提示
  } finally {
    deviceLoading.value = false;
  }
}

/** 切换守护对象：回到第一页并重查设备 */
function handleSubjectChange() {
  deviceQuery.pageNo = 1;
  loadDevices();
}

/** 表格分页变化 */
function handleTableChange(pagination: {
  current?: number;
  pageSize?: number;
}) {
  deviceQuery.pageNo = pagination.current || 1;
  deviceQuery.pageSize = pagination.pageSize || 10;
  loadDevices();
}

/** 行内绑定：主控下未绑定的设备一键绑定到当前守护 */
async function handleRowBind(row: GuardDeviceApi.HubDevice) {
  if (!activeSubjectId.value) return;
  try {
    await assignDevice({
      deviceId: row.deviceId,
      subjectId: activeSubjectId.value,
    });
    toast('success', '设备绑定成功');
    await loadDevices();
    await loadSubjects(activeSubjectId.value);
  } catch {
    // 错误已由全局请求拦截器提示
  }
}

/** 行内解绑：仅删除守护-设备绑定行，会员 App 端的认领关系不受影响 */
async function handleRowUnbind(row: GuardDeviceApi.HubDevice) {
  if (!activeSubjectId.value) return;
  try {
    await unassignDevice({
      deviceId: Number(row.deviceId),
      subjectId: activeSubjectId.value,
    });
    toast('success', '设备解绑成功');
    await loadDevices();
    await loadSubjects(activeSubjectId.value);
  } catch {
    // 错误已由全局请求拦截器提示
  }
}

const deviceColumns = [
  { title: '设备ID', dataIndex: 'deviceId', width: 120 },
  { title: '设备名称', dataIndex: 'deviceName' },
  { title: '序列号', dataIndex: 'serialNo', width: 160 },
  { title: '状态', dataIndex: 'state', width: 100 },
  { title: '已绑定', dataIndex: 'bound', width: 90 },
  { title: '操作', key: 'action', width: 100 },
];

function stateText(state: null | number) {
  return state == null ? '—' : (stateLabels[state] ?? String(state));
}

function stateColor(state: null | number): string {
  if (state === 1) return 'green';
  if (state === 2) return 'default';
  return 'orange';
}

/** 新建守护弹窗 */
const createOpen = ref(false);
const createForm = reactive({
  name: '',
  hubDeviceId: null as null | number,
});

function openCreate() {
  createForm.name = '';
  createForm.hubDeviceId = null;
  createOpen.value = true;
}

async function submitCreate() {
  if (!props.userId) return;
  if (!createForm.hubDeviceId) {
    toast('warning', '请输入老人主控设备ID');
    return;
  }
  try {
    const subjectId = await createMemberSubject({
      memberId: props.userId,
      name: createForm.name.trim() || undefined,
      hubDeviceId: createForm.hubDeviceId,
    });
    createOpen.value = false;
    toast('success', '守护对象创建成功');
    await loadSubjects(subjectId);
  } catch {
    // 错误已由全局请求拦截器提示
  }
}

/** 改主控弹窗：清空并保存即解除主控（已绑定行级联同步） */
const hubOpen = ref(false);
const hubForm = reactive({ hubDeviceId: null as null | number });

function openHub() {
  hubForm.hubDeviceId = activeSubject.value?.hubDeviceId ?? null;
  hubOpen.value = true;
}

async function submitHub() {
  if (!activeSubjectId.value) return;
  try {
    await updateSubjectHub(hubForm.hubDeviceId, activeSubjectId.value);
    hubOpen.value = false;
    toast('success', '主控设备ID修改成功');
    await loadSubjects(activeSubjectId.value);
  } catch {
    // 错误已由全局请求拦截器提示
  }
}

/** 绑定设备弹窗（手输设备编号：标签 SN 可含字母，或数字平台 ID，后端 SN 优先解析；
 * 输入时防抖模糊搜索回显下拉，选中候选即填入其 SN） */
const bindOpen = ref(false);
const bindForm = reactive({ deviceId: '' });
const deviceOptions = ref<{ label: string; value: string }[]>([]);
let deviceSearchTimer: ReturnType<typeof setTimeout> | undefined;

function openBind() {
  bindForm.deviceId = '';
  deviceOptions.value = [];
  bindOpen.value = true;
}

function onDeviceSearch(keyword: string) {
  if (deviceSearchTimer) clearTimeout(deviceSearchTimer);
  const kw = keyword.trim();
  if (!kw) {
    deviceOptions.value = [];
    return;
  }
  deviceSearchTimer = setTimeout(async () => {
    try {
      const list = await searchGuardDevices(kw);
      deviceOptions.value = list.map((d) => ({
        label: `${d.deviceName}（${d.serialNo ?? '无SN'} · ID ${d.deviceId}）`,
        value: d.serialNo || d.deviceId,
      }));
    } catch {
      // 错误已由全局请求拦截器提示，候选清空即可
      deviceOptions.value = [];
    }
  }, 300);
}

async function submitBind() {
  if (!activeSubjectId.value) return;
  const deviceId = bindForm.deviceId.trim();
  if (!deviceId) {
    toast('warning', '请输入设备编号');
    return;
  }
  try {
    await assignDevice({
      deviceId,
      subjectId: activeSubjectId.value,
    });
    bindOpen.value = false;
    toast('success', '设备绑定成功');
    await loadDevices();
    await loadSubjects(activeSubjectId.value);
  } catch {
    // 错误已由全局请求拦截器提示
  }
}

/** 重命名守护弹窗（同会员下不可与其它守护重名） */
const renameOpen = ref(false);
const renameForm = reactive({ name: '' });

function openRename() {
  renameForm.name = activeSubject.value?.subjectName || '';
  renameOpen.value = true;
}

async function submitRename() {
  if (!activeSubjectId.value) return;
  const name = renameForm.name.trim();
  if (!name) {
    toast('warning', '请输入守护名称');
    return;
  }
  try {
    await renameSubject(name, activeSubjectId.value);
    renameOpen.value = false;
    toast('success', '守护名称修改成功');
    await loadSubjects(activeSubjectId.value);
  } catch {
    // 错误已由全局请求拦截器提示
  }
}

onMounted(() => {
  loadSubjects();
});
</script>

<template>
  <div>
    <div class="mb-3 flex flex-wrap items-center gap-2">
      <span class="text-sm font-medium">守护对象：</span>
      <Select
        v-model:value="activeSubjectId"
        :options="subjectOptions"
        class="w-64"
        placeholder="该会员暂无守护对象"
        @change="handleSubjectChange"
      />
      <Button @click="openCreate">新建守护</Button>
      <Button :disabled="!activeSubjectId" @click="openRename"> 重命名 </Button>
      <Button :disabled="!activeSubjectId" @click="openHub">改主控</Button>
      <Button :disabled="!activeSubjectId" type="primary" @click="openBind">
        绑定设备
      </Button>
      <span
        v-if="activeSubject?.hubDeviceId"
        class="ml-2 text-sm text-gray-500"
      >
        主控设备ID：{{ activeSubject.hubDeviceId }}
      </span>
    </div>
    <div v-if="activeSubject && !activeSubject.hubDeviceId" class="mb-3">
      <Tag color="orange">
        该守护对象未绑定主控（中控）设备：绑定普通设备前需先绑定主控设备
      </Tag>
    </div>
    <Empty
      v-if="!loading && !subjects.length"
      description="该会员暂无守护对象，点击「新建守护」创建"
    />
    <Table
      v-else
      :columns="deviceColumns"
      :data-source="devices"
      :loading="deviceLoading"
      :pagination="{
        current: deviceQuery.pageNo,
        pageSize: deviceQuery.pageSize,
        total: deviceTotal,
        showSizeChanger: true,
        showTotal: (total: number) => `共 ${total} 条`,
      }"
      row-key="deviceId"
      size="small"
      @change="handleTableChange"
    >
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'state'">
          <Tag :color="stateColor(record.state)">
            {{ stateText(record.state) }}
          </Tag>
        </template>
        <template v-else-if="column.dataIndex === 'bound'">
          <Tag v-if="record.bound" color="green">已绑定</Tag>
          <Tag v-else>未绑定</Tag>
        </template>
        <template v-else-if="column.key === 'action'">
          <Button
            v-if="!record.bound"
            size="small"
            type="link"
            @click="handleRowBind(record as GuardDeviceApi.HubDevice)"
          >
            绑定
          </Button>
          <Popconfirm
            v-else
            title="解绑后该会员立即失去此设备可见性，确认解绑？"
            @confirm="handleRowUnbind(record as GuardDeviceApi.HubDevice)"
          >
            <Button danger size="small" type="link">解绑</Button>
          </Popconfirm>
        </template>
      </template>
    </Table>

    <Modal v-model:open="createOpen" title="新建守护对象" @ok="submitCreate">
      <div class="flex flex-col gap-4 py-2">
        <div>
          <div class="mb-1 text-sm">
            守护名称（留空默认「我的守护」+ 自动编号）
          </div>
          <Input
            v-model:value="createForm.name"
            :maxlength="64"
            placeholder="如：爷爷的家"
          />
        </div>
        <div>
          <div class="mb-1 text-sm">
            老人主控设备ID（必填；主控与守护对象暂为1对1，已被其他守护占用的主控会被拒绝）
          </div>
          <InputNumber
            v-model:value="createForm.hubDeviceId"
            :min="1"
            class="w-full"
            placeholder="主控设备ID"
          />
        </div>
      </div>
    </Modal>

    <Modal v-model:open="hubOpen" title="修改主控设备ID" @ok="submitHub">
      <div class="flex flex-col gap-4 py-2">
        <div>
          <div class="mb-1 text-sm">
            守护对象：{{ activeSubject?.subjectName }}
          </div>
        </div>
        <div>
          <div class="mb-1 text-sm">
            新主控设备ID（主控与守护对象暂为1对1，重复占用会被拒绝；清空并保存即解除主控）
          </div>
          <InputNumber
            v-model:value="hubForm.hubDeviceId"
            :min="1"
            class="w-full"
            placeholder="新主控设备ID（留空解除）"
          />
        </div>
      </div>
    </Modal>

    <Modal
      v-model:open="bindOpen"
      title="绑定设备（手输设备编号）"
      @ok="submitBind"
    >
      <div class="flex flex-col gap-4 py-2">
        <div>
          <div class="mb-1 text-sm">
            绑定到守护对象：{{ activeSubject?.subjectName }}
          </div>
        </div>
        <div>
          <div class="mb-1 text-sm">
            设备编号（输入后下拉候选回显，也可直接手输；中控设备将绑定为该守护的主控，主控与守护暂为1对1；普通设备需守护对象已绑主控；绑定后同步添加到会员设备，与小程序添加设备一致）
          </div>
          <AutoComplete
            v-model:value="bindForm.deviceId"
            :options="deviceOptions"
            :maxlength="64"
            class="w-full"
            placeholder="输入设备编号/名称搜索或手输"
            @search="onDeviceSearch"
          />
        </div>
      </div>
    </Modal>

    <Modal v-model:open="renameOpen" title="重命名守护对象" @ok="submitRename">
      <div class="py-2">
        <div class="mb-1 text-sm">新名称（同会员下不可与其它守护重名）</div>
        <Input
          v-model:value="renameForm.name"
          :maxlength="64"
          placeholder="如：爷爷的家"
        />
      </div>
    </Modal>
  </div>
</template>
