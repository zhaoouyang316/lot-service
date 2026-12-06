import type { VbenFormSchema } from '#/adapter/form';
import type { VxeTableGridOptions } from '#/adapter/vxe-table';
import type { IotYunfanApi } from '#/api/iot/yunfan';

import { z } from '#/adapter/form';

/**
 * 云帆 FDV6-W 属性目录与命令日志列定义。
 *
 * [IOT-DEPLOY] owner=iot-server; modes=integrated,standalone。
 * 属性目录镜像后端 IotThirdPartyModelTemplateEnum.FALL_DETECTOR_FDV6W（单一事实源在后端模板，
 * 前端仅用于 get 键选择 / set 表单值域提示 / 响应值展示）；后端 YunfanCommandService 按模板
 * accessMode=rw 与值域强校验，前端提示不替代后端校验（IOT-18）。
 */

export type YunfanPropertyGroup = 'config' | 'info' | 'monitor';

export interface YunfanProperty {
  identifier: string;
  name: string;
  access: 'r' | 'rw';
  type: 'enum' | 'number' | 'struct' | 'text';
  group: YunfanPropertyGroup;
  unit?: string;
  min?: number;
  max?: number;
  options?: { label: string; value: number }[];
}

const ON_OFF = [
  { label: '关', value: 0 },
  { label: '开', value: 1 },
];

/** FDV6-W 全属性（监测 r / 配置 rw / 信息 r），顺序与后端模板一致 */
export const YUNFAN_PROPERTIES: YunfanProperty[] = [
  // 实时监测（accessMode=r）
  {
    identifier: 'online',
    name: '在线离线',
    access: 'r',
    type: 'enum',
    group: 'monitor',
    options: [
      { label: '离线', value: 0 },
      { label: '在线', value: 1 },
    ],
  },
  {
    identifier: 'heartBeat',
    name: '心跳包',
    access: 'r',
    type: 'enum',
    group: 'monitor',
    options: [
      { label: '异常', value: 0 },
      { label: '正常', value: 1 },
    ],
  },
  {
    identifier: 'someoneExists',
    name: '人体存在',
    access: 'r',
    type: 'enum',
    group: 'monitor',
    options: [
      { label: '无人', value: 0 },
      { label: '有人', value: 1 },
    ],
  },
  {
    identifier: 'motionStatus',
    name: '运动信息',
    access: 'r',
    type: 'enum',
    group: 'monitor',
    options: [
      { label: '无', value: 0 },
      { label: '静止', value: 1 },
      { label: '活跃', value: 2 },
    ],
  },
  {
    identifier: 'movementSigns',
    name: '运动体征参数',
    access: 'r',
    type: 'number',
    group: 'monitor',
    min: 0,
    max: 100,
  },
  {
    identifier: 'fallStatus',
    name: '跌倒状态',
    access: 'r',
    type: 'enum',
    group: 'monitor',
    options: [
      { label: '未跌倒', value: 0 },
      { label: '跌倒', value: 1 },
    ],
  },
  {
    identifier: 'fallPosition',
    name: '跌倒位置',
    access: 'r',
    type: 'struct',
    group: 'monitor',
  },
  {
    identifier: 'residentStatus',
    name: '静止驻留',
    access: 'r',
    type: 'enum',
    group: 'monitor',
    options: [
      { label: '无', value: 0 },
      { label: '有', value: 1 },
    ],
  },
  {
    identifier: 'askForHelp',
    name: '语音求助',
    access: 'r',
    type: 'enum',
    group: 'monitor',
    options: [
      { label: '正常', value: 0 },
      { label: '告警', value: 1 },
    ],
  },
  // 设备配置（accessMode=rw，供下行 set）
  {
    identifier: 'installHeight',
    name: '安装高度',
    access: 'rw',
    type: 'number',
    group: 'config',
    unit: 'cm',
    min: 0,
    max: 300,
  },
  {
    identifier: 'humanSwitch',
    name: '人体功能开关',
    access: 'rw',
    type: 'enum',
    group: 'config',
    options: ON_OFF,
  },
  {
    identifier: 'fallSwitch',
    name: '跌倒开关',
    access: 'rw',
    type: 'enum',
    group: 'config',
    options: ON_OFF,
  },
  {
    identifier: 'fallHeightThreshold',
    name: '跌倒高度阈值',
    access: 'rw',
    type: 'number',
    group: 'config',
    unit: 'cm',
    min: 30,
    max: 100,
  },
  {
    identifier: 'fallDuration',
    name: '跌倒时长',
    access: 'rw',
    type: 'number',
    group: 'config',
    unit: 's',
    min: 0,
    max: 65_535,
  },
  {
    identifier: 'residentWarningDuration',
    name: '驻留时长',
    access: 'rw',
    type: 'number',
    group: 'config',
    unit: 's',
    min: 0,
    max: 65_535,
  },
  {
    identifier: 'residentWarningDurationSwitch',
    name: '驻留开关',
    access: 'rw',
    type: 'enum',
    group: 'config',
    options: ON_OFF,
  },
  {
    identifier: 'sound_switch',
    name: '语音开关',
    access: 'rw',
    type: 'enum',
    group: 'config',
    options: ON_OFF,
  },
  // 设备信息（accessMode=r）
  {
    identifier: 'initFinish',
    name: '初始化完成',
    access: 'r',
    type: 'enum',
    group: 'info',
    options: [
      { label: '未完成', value: 0 },
      { label: '完成', value: 1 },
    ],
  },
  {
    identifier: 'hardwareModel',
    name: '硬件型号',
    access: 'r',
    type: 'text',
    group: 'info',
  },
  {
    identifier: 'firmwareVersionWiFi',
    name: 'WIFI固件版本',
    access: 'r',
    type: 'text',
    group: 'info',
  },
  {
    identifier: 'firmwareVersion',
    name: '雷达固件版本',
    access: 'r',
    type: 'text',
    group: 'info',
  },
  {
    identifier: 'firmwareVersionProduct',
    name: '设备软件版本',
    access: 'r',
    type: 'text',
    group: 'info',
  },
];

/** 可写属性（set 表单字段来源） */
export const WRITABLE_PROPERTIES = YUNFAN_PROPERTIES.filter(
  (p) => p.access === 'rw',
);
/** 全部可读属性键（get 默认全选；后端 READABLE=模板全部 identifiers） */
export const ALL_READABLE_KEYS = YUNFAN_PROPERTIES.map((p) => p.identifier);
/** get 键多选选项 */
export const GET_KEY_OPTIONS = YUNFAN_PROPERTIES.map((p) => ({
  label: `${p.name}（${p.identifier}）`,
  value: p.identifier,
}));

const PROPERTY_MAP = new Map(YUNFAN_PROPERTIES.map((p) => [p.identifier, p]));

export const GROUP_LABEL: Record<YunfanPropertyGroup, string> = {
  monitor: '实时监测',
  config: '设备配置',
  info: '设备信息',
};

/** 命令状态中文（色映射在各端 index.vue 按 UI 库定义） */
export const COMMAND_STATUS_TEXT: Record<string, string> = {
  PENDING: '待下发',
  SENT: '已下发',
  SUCCESS: '成功',
  FAIL: '失败',
  TIMEOUT: '超时',
};
/** 命令终态（轮询停止条件） */
export const COMMAND_TERMINAL_STATUSES = new Set([
  'FAIL',
  'SUCCESS',
  'TIMEOUT',
]);

/** 动作事件类型中文（色映射在各端 index.vue 按 UI 库定义） */
export const EVENT_TYPE_TEXT: Record<string, string> = {
  FALL: '跌倒',
  HELP: '呼救',
  RESIDENT: '静止驻留',
};

/**
 * 格式化属性响应值（FDV6-W 响应 params 值均为字符串）：
 * enum→标签（原始值），number→值+单位，struct→x/y，text→原文；未知键原样展示。
 */
export function formatPropertyValue(identifier: string, raw: any): string {
  if (raw === undefined || raw === null || raw === '') {
    return '-';
  }
  const prop = PROPERTY_MAP.get(identifier);
  if (!prop) {
    return typeof raw === 'object' ? JSON.stringify(raw) : String(raw);
  }
  if (prop.type === 'enum') {
    const n = Number(raw);
    const opt = prop.options?.find((o) => o.value === n);
    return opt ? `${opt.label}（${n}）` : String(raw);
  }
  if (prop.type === 'number') {
    return prop.unit ? `${raw} ${prop.unit}` : String(raw);
  }
  if (prop.type === 'struct') {
    if (typeof raw === 'object' && raw) {
      return `x=${raw.x ?? '-'}, y=${raw.y ?? '-'}`;
    }
    return String(raw);
  }
  return String(raw);
}

/** 设置属性表单（仅 rw 属性；留空表示不下发该属性，提交时过滤空值） */
export function useSetFormSchema(): VbenFormSchema[] {
  return WRITABLE_PROPERTIES.map((prop) => {
    if (prop.type === 'enum') {
      return {
        fieldName: prop.identifier,
        label: prop.name,
        component: 'Select',
        componentProps: {
          options: prop.options,
          placeholder: '不修改',
          allowClear: true,
        },
        help: '留空表示不下发该属性',
      } as VbenFormSchema;
    }
    return {
      fieldName: prop.identifier,
      label: prop.unit ? `${prop.name}（${prop.unit}）` : prop.name,
      component: 'InputNumber',
      componentProps: {
        min: prop.min,
        max: prop.max,
        placeholder: '不修改',
        class: 'w-full',
      },
      rules: z
        .number()
        .min(prop.min ?? 0, `不能小于 ${prop.min}`)
        .max(prop.max ?? 0, `不能大于 ${prop.max}`)
        .optional()
        .nullable(),
      help: `值域 ${prop.min}~${prop.max}${prop.unit ? ` ${prop.unit}` : ''}；留空表示不下发`,
    } as VbenFormSchema;
  });
}

/** 命令日志列（设备维护页命令日志区块，05 §1.4） */
export function useCommandGridColumns(): VxeTableGridOptions<IotYunfanApi.CommandLog>['columns'] {
  return [
    { field: 'id', title: '编号', width: 80 },
    {
      field: 'commandType',
      title: '类型',
      width: 80,
      slots: { default: 'commandType' },
    },
    { field: 'requestKeys', title: '请求属性', minWidth: 160 },
    {
      field: 'status',
      title: '状态',
      width: 100,
      slots: { default: 'commandStatus' },
    },
    {
      field: 'response',
      title: '响应原文',
      minWidth: 200,
      slots: { default: 'response' },
    },
    { field: 'errorMsg', title: '失败原因', minWidth: 140 },
    {
      field: 'sentAt',
      title: '发布时间',
      minWidth: 170,
      formatter: 'formatDateTime',
    },
    {
      field: 'respondedAt',
      title: '响应时间',
      minWidth: 170,
      formatter: 'formatDateTime',
    },
    {
      field: 'createTime',
      title: '创建时间',
      minWidth: 170,
      formatter: 'formatDateTime',
    },
  ];
}

/** 事件日志列（设备维护页「事件日志」页签，yunfan-eventlog-v1） */
export function useEventGridColumns(): VxeTableGridOptions<IotYunfanApi.EventLog>['columns'] {
  return [
    { field: 'id', title: '编号', width: 80 },
    {
      field: 'eventType',
      title: '动作',
      width: 110,
      slots: { default: 'eventType' },
    },
    { field: 'eventKey', title: '触发属性', width: 140 },
    { field: 'eventValue', title: '触发值', width: 80 },
    {
      field: 'prevValue',
      title: '前值',
      width: 90,
      slots: { default: 'eventPrev' },
    },
    {
      field: 'params',
      title: '报文原文',
      minWidth: 220,
      slots: { default: 'eventParams' },
    },
    {
      field: 'receivedAt',
      title: '接收时间',
      minWidth: 170,
      formatter: 'formatDateTime',
    },
    {
      field: 'createTime',
      title: '创建时间',
      minWidth: 170,
      formatter: 'formatDateTime',
    },
  ];
}
