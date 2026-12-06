<!-- 设备物模型 -> 运行状态 -> 查看数据（设备的属性值历史）-->
<script lang="ts" setup>
import type { Dayjs } from 'dayjs';

import type { EchartsUIType } from '@vben/plugins/echarts';

import type { IotDeviceApi } from '#/api/iot/device/device';
import type { ThirdPartyHistoryPoint } from '#/api/iot/third-party';

import { computed, nextTick, reactive, ref, watch } from 'vue';

import { DeviceTypeEnum, IoTDataSpecsDataTypeEnum } from '@vben/constants';
import { IconifyIcon } from '@vben/icons';
import { EchartsUI, useEcharts } from '@vben/plugins/echarts';
import { formatDate } from '@vben/utils';

import {
  Alert,
  Button,
  Empty,
  message,
  Modal,
  Select,
  Space,
  SpaceCompact,
  Spin,
  Table,
  Tag,
} from 'antdv-next';
import dayjs from 'dayjs';

import { getHistoryDevicePropertyList } from '#/api/iot/device/device';
import { getThirdPartyHistory } from '#/api/iot/third-party';
import ShortcutDateRangePicker from '#/components/shortcut-date-range-picker/shortcut-date-range-picker.vue';

const props = defineProps<{ deviceId: number; deviceType?: number }>();

/** [IOT-DEPLOY] IOT-18 三方隔离：仅 deviceType=3 走聚合/分页；直连(0)、网关子设备(1)、网关(2) 全部沿用原 history-list 全量查询与原单线图表 */
const isThirdParty = computed(
  () => props.deviceType === DeviceTypeEnum.THIRD_PARTY,
);

const dialogVisible = ref(false); // 弹窗的是否展示
const loading = ref(false);
const viewMode = ref<'chart' | 'list'>('chart'); // 视图模式状态
const list = ref<Array<IotDeviceApi.DeviceProperty & { _rowKey: string }>>([]); // 列表的数据
const total = ref(0); // 总数据量
const thingModelDataType = ref<string>(''); // 物模型数据类型
const propertyIdentifier = ref<string>(''); // 属性标识符

const dateRange = ref<[string, string]>([
  dayjs().format('YYYY-MM-DD'),
  dayjs().format('YYYY-MM-DD'),
]); // 时间范围（仅日期，不包含时分秒），默认今天

const queryParams = reactive({
  deviceId: -1,
  identifier: '',
  times: formatDateRangeWithTime(dateRange.value),
});

// Echarts 相关
const chartRef = ref<EchartsUIType>();
const { renderEcharts } = useEcharts(chartRef);

/** 不支持图表展示的数据类型列表 */
const CHART_DISABLED_DATA_TYPES = [
  IoTDataSpecsDataTypeEnum.ARRAY, // 数组
  IoTDataSpecsDataTypeEnum.STRUCT, // 结构体
  IoTDataSpecsDataTypeEnum.TEXT, // 文本型
  IoTDataSpecsDataTypeEnum.BOOL, // 布尔型
  IoTDataSpecsDataTypeEnum.ENUM, // 枚举型
  IoTDataSpecsDataTypeEnum.DATE, // 时间型
] as const;

/** 判断是否支持图表展示（仅数值类型支持：int、float、double） */
const canShowChart = computed(() => {
  if (!thingModelDataType.value) return false;
  return !CHART_DISABLED_DATA_TYPES.includes(
    thingModelDataType.value as (typeof CHART_DISABLED_DATA_TYPES)[number],
  );
});

/** 判断是否为复杂数据类型（用于格式化显示） */
const isComplexDataType = computed(() => {
  if (!thingModelDataType.value) return false;
  return (
    thingModelDataType.value === IoTDataSpecsDataTypeEnum.ARRAY ||
    thingModelDataType.value === IoTDataSpecsDataTypeEnum.STRUCT
  );
});

/** 最大值统计 */
const maxValue = computed(() => {
  if (!canShowChart.value || list.value.length === 0) return '-';
  const values = list.value
    .map((item) => Number(item.value))
    .filter((value) => !Number.isNaN(value));
  return values.length > 0 ? Math.max(...values).toFixed(2) : '-';
});

/** 最小值统计 */
const minValue = computed(() => {
  if (!canShowChart.value || list.value.length === 0) return '-';
  const values = list.value
    .map((item) => Number(item.value))
    .filter((value) => !Number.isNaN(value));
  return values.length > 0 ? Math.min(...values).toFixed(2) : '-';
});

/** 平均值统计 */
const avgValue = computed(() => {
  if (!canShowChart.value || list.value.length === 0) return '-';
  const values = list.value
    .map((item) => Number(item.value))
    .filter((value) => !Number.isNaN(value));
  if (values.length === 0) return '-';
  let sum = 0;
  for (const value of values) {
    sum += value;
  }
  return (sum / values.length).toFixed(2);
});

/** 将日期范围转换为带时分秒的格式 */
function formatDateRangeWithTime(dates: [string, string]): [string, string] {
  return [`${dates[0]} 00:00:00`, `${dates[1]} 23:59:59`];
}

const tableColumns = computed(() => [
  {
    title: '序号',
    key: 'index',
    width: 80,
    align: 'center' as const,
    render: (_value: unknown, _record: unknown, index: number) => index + 1,
  },
  {
    title: '时间',
    key: 'updateTime',
    dataIndex: 'updateTime',
    width: 200,
    align: 'center' as const,
  },
  {
    title: '属性值',
    key: 'value',
    dataIndex: 'value',
    align: 'center' as const,
  },
]); // 表格列配置

/** 获得设备历史数据 */
async function getList() {
  loading.value = true;
  try {
    const data = await getHistoryDevicePropertyList(queryParams);
    list.value = (data || []).map((item, idx) => ({
      ...item,
      _rowKey: `${item.updateTime ?? ''}-${idx}`, // 后端直接返回数组，仅含 value/updateTime，给每行补 _rowKey 保证唯一
    }));
    total.value = list.value.length;

    // 如果是图表模式且支持图表展示，等待渲染图表
    if (
      viewMode.value === 'chart' &&
      canShowChart.value &&
      list.value.length > 0
    ) {
      await renderChartWhenReady();
    }
  } catch {
    message.error('获取数据失败');
    list.value = [];
    total.value = 0;
  } finally {
    loading.value = false;
  }
}

/** 确保图表容器已经可见后再渲染 */
async function renderChartWhenReady() {
  if (!list.value || list.value.length === 0) {
    return;
  }
  // 等待 Modal、Card loading 状态、v-show 等 DOM 更新完成
  await nextTick();
  await nextTick();
  renderChart();
}

/** 渲染图表 */
function renderChart() {
  if (!list.value || list.value.length === 0) {
    return;
  }

  const times = list.value.map((item) =>
    formatDate(new Date(item.updateTime), 'YYYY-MM-DD HH:mm:ss'),
  );
  const values = list.value.map((item) => Number(item.value));

  renderEcharts({
    title: {
      text: '属性值趋势',
      left: 'center',
      textStyle: {
        fontSize: 16,
        fontWeight: 'normal',
      },
    },
    grid: {
      left: 60,
      right: 60,
      bottom: 100,
      top: 80,
      containLabel: true,
    },
    tooltip: {
      trigger: 'axis',
      axisPointer: {
        type: 'cross',
      },
    },
    xAxis: {
      type: 'category',
      boundaryGap: false,
      name: '时间',
      nameTextStyle: {
        padding: [10, 0, 0, 0],
      },
      data: times,
    },
    yAxis: {
      type: 'value',
      name: '属性值',
      nameTextStyle: {
        padding: [0, 0, 10, 0],
      },
    },
    series: [
      {
        name: '属性值',
        type: 'line',
        smooth: true,
        symbol: 'circle',
        symbolSize: 6,
        lineStyle: {
          width: 2,
          color: '#1890FF',
        },
        itemStyle: {
          color: '#1890FF',
        },
        areaStyle: {
          color: {
            type: 'linear',
            x: 0,
            y: 0,
            x2: 0,
            y2: 1,
            colorStops: [
              {
                offset: 0,
                color: 'rgba(24, 144, 255, 0.3)',
              },
              {
                offset: 1,
                color: 'rgba(24, 144, 255, 0.05)',
              },
            ],
          },
        },
        data: values,
      },
    ],
    dataZoom: [
      {
        type: 'inside',
        start: 0,
        end: 100,
      },
      {
        type: 'slider',
        height: 30,
        bottom: 20,
      },
    ],
  });
}

// ==========================================================================================
// 以下为新增：三方设备（deviceType=3）专属历史数据链路（IOT-18 三方隔离）
// 上方的 getList / renderChartWhenReady / renderChart / maxValue / minValue / avgValue /
// tableColumns 逐字未改；三方设备不进入这些函数，也不读写 list / total / loading。
// 直连(0)、网关子设备(1)、网关(2) 不会进入本区块的任何代码。
// ==========================================================================================

/** 三方历史数据行：chart 模式为聚合点（含最高/最低值与样本数），list 模式为原始记录 */
type ThirdPartyRow = ThirdPartyHistoryPoint & { _rowKey: string };

const thirdPartyList = ref<ThirdPartyRow[]>([]); // 三方的列表数据（与原 list 完全独立）
const thirdPartyTotal = ref(0); // 当前结果条数（chart 为聚合点数，list 为本页条数）
const thirdPartyLoading = ref(false);
const thirdPartyPageNo = ref(1); // 原始记录分页页码
const thirdPartyPageSize = ref(100); // 原始记录每页条数
const thirdPartyHasMore = ref(false); // 是否还有下一页（后端按 pageSize+1 探测，不返回总条数）
const thirdPartyIntervalSeconds = ref(0); // 服务端计算出的聚合窗口秒数
const thirdPartyAggregated = ref(false); // 本次结果是否为聚合结果
const thirdPartyQueryError = ref(''); // 查询异常说明（超时等）
const thirdPartyOpenToken = ref(0); // 每次打开弹窗自增，强制重挂载时间选择器，使其 onMounted 成为唯一查询触发源

/** 请求序号：仅最后一次查询的结果允许落到界面，避免旧响应覆盖新数据 */
let thirdPartyQuerySeq = 0;
/** 在飞请求指纹：同参数重复触发直接复用，消除重复请求 */
let thirdPartyInflightKey = '';

// 三方图表使用独立的 EchartsUI 实例，不复用原 chartRef / renderEcharts
const thirdPartyChartRef = ref<EchartsUIType>();
const { renderEcharts: renderThirdPartyEcharts } =
  useEcharts(thirdPartyChartRef);

/** 将任意值转为可参与统计的数值，无效值返回 null */
function toNumberOrNull(value: unknown): null | number {
  if (value === null || value === undefined || value === '') return null;
  const num = Number(value);
  return Number.isNaN(num) ? null : num;
}

/** 聚合窗口秒数转为可读描述 */
function formatThirdPartyInterval(seconds: number) {
  if (!seconds || seconds <= 0) return '-';
  if (seconds % 3600 === 0) return `${seconds / 3600} 小时`;
  if (seconds % 60 === 0) return `${seconds / 60} 分钟`;
  return `${seconds} 秒`;
}

/** 当前聚合窗口的可读描述 */
const thirdPartyIntervalLabel = computed(() =>
  formatThirdPartyInterval(thirdPartyIntervalSeconds.value),
);

/** 判断是否为超时错误：全局拦截器已弹本地化超时提示，此处只补内联建议，不叠加 toast */
function isThirdPartyTimeoutError(error: any) {
  const code = `${error?.code ?? ''}`;
  const text = `${error?.message ?? ''}`.toLowerCase();
  return (
    code === 'ECONNABORTED' || code === 'ETIMEDOUT' || text.includes('timeout')
  );
}

/** 三方最大值：聚合结果取各窗口 maxValue 的最大值（而非各窗口平均值），保证极值不失真 */
const thirdPartyMaxValue = computed(() => {
  if (!canShowChart.value || thirdPartyList.value.length === 0) return '-';
  let maxValue: null | number = null;
  for (const item of thirdPartyList.value) {
    const value = thirdPartyAggregated.value
      ? toNumberOrNull(item.maxValue ?? item.value)
      : toNumberOrNull(item.value);
    if (value === null) continue;
    if (maxValue === null || value > maxValue) maxValue = value;
  }
  return maxValue === null ? '-' : maxValue.toFixed(2);
});

/** 三方最小值：聚合结果取各窗口 minValue 的最小值 */
const thirdPartyMinValue = computed(() => {
  if (!canShowChart.value || thirdPartyList.value.length === 0) return '-';
  let minValue: null | number = null;
  for (const item of thirdPartyList.value) {
    const value = thirdPartyAggregated.value
      ? toNumberOrNull(item.minValue ?? item.value)
      : toNumberOrNull(item.value);
    if (value === null) continue;
    if (minValue === null || value < minValue) minValue = value;
  }
  return minValue === null ? '-' : minValue.toFixed(2);
});

/** 三方平均值：聚合结果按样本数加权，避免各窗口样本量不同导致偏差 */
const thirdPartyAvgValue = computed(() => {
  if (!canShowChart.value || thirdPartyList.value.length === 0) return '-';
  if (!thirdPartyAggregated.value) {
    let sum = 0;
    let count = 0;
    for (const item of thirdPartyList.value) {
      const value = toNumberOrNull(item.value);
      if (value === null) continue;
      sum += value;
      count++;
    }
    return count === 0 ? '-' : (sum / count).toFixed(2);
  }
  let weightedSum = 0;
  let weightTotal = 0;
  let plainSum = 0;
  let plainCount = 0;
  thirdPartyList.value.forEach((item) => {
    const value = toNumberOrNull(item.value);
    if (value === null) return;
    const count = toNumberOrNull(item.sampleCount);
    if (count !== null && count > 0) {
      weightedSum += value * count;
      weightTotal += count;
    } else {
      plainSum += value;
      plainCount += 1;
    }
  });
  if (weightTotal > 0) return (weightedSum / weightTotal).toFixed(2);
  return plainCount > 0 ? (plainSum / plainCount).toFixed(2) : '-';
});

/** 三方表格列：序号叠加页偏移（原 tableColumns 不带偏移，保持不动） */
const thirdPartyTableColumns = computed(() => [
  {
    title: '序号',
    key: 'index',
    width: 80,
    align: 'center' as const,
    render: (_value: unknown, _record: unknown, index: number) =>
      (thirdPartyPageNo.value - 1) * thirdPartyPageSize.value + index + 1,
  },
  {
    title: '时间',
    key: 'updateTime',
    dataIndex: 'updateTime',
    width: 200,
    align: 'center' as const,
  },
  {
    title: '属性值',
    key: 'value',
    dataIndex: 'value',
    align: 'center' as const,
  },
]);

/** 三方查询模式：图表视图且属性可绘图时走服务端聚合，其余场景走原始记录分页 */
function resolveThirdPartyMode(): 'chart' | 'list' {
  return viewMode.value === 'chart' && canShowChart.value ? 'chart' : 'list';
}

/**
 * 获得三方设备历史数据（新增函数，不复用也不修改 getList）。
 * chart：服务端按时间窗聚合，返回平均值 + 最高/最低值 + 样本数，点数有界（约 2000）；
 * list：原始记录分页，后端按 pageSize+1 探测 hasMore，不返回总条数。
 * @param force true 时忽略同参数在飞请求的复用（刷新/翻页/切视图必须真正重查）
 */
async function getThirdPartyList(force = false) {
  const mode = resolveThirdPartyMode();
  const key = [
    queryParams.deviceId,
    queryParams.identifier,
    queryParams.times.join('~'),
    mode,
    thirdPartyPageNo.value,
    thirdPartyPageSize.value,
  ].join('|');
  // 同一组参数正在飞行时直接复用，消除重复触发
  if (!force && key === thirdPartyInflightKey) {
    return;
  }

  const seq = ++thirdPartyQuerySeq;
  thirdPartyInflightKey = key;
  thirdPartyLoading.value = true;
  thirdPartyQueryError.value = '';
  try {
    const data = await getThirdPartyHistory({
      deviceId: queryParams.deviceId,
      identifier: queryParams.identifier,
      mode,
      pageNo: thirdPartyPageNo.value,
      pageSize: thirdPartyPageSize.value,
      times: queryParams.times,
    });
    // 过期响应直接丢弃，不得覆盖更新一次的查询结果
    if (seq !== thirdPartyQuerySeq) return;
    thirdPartyAggregated.value = !!data?.aggregated && mode === 'chart';
    thirdPartyIntervalSeconds.value = data?.intervalSeconds ?? 0;
    thirdPartyHasMore.value = !!data?.hasMore;
    thirdPartyList.value = (data?.list || []).map((item, idx) => ({
      ...item,
      _rowKey: `${item.updateTime ?? ''}-${idx}`,
    }));
    thirdPartyTotal.value = thirdPartyList.value.length;

    // 图表模式且属性可绘图时渲染聚合图表
    if (
      viewMode.value === 'chart' &&
      canShowChart.value &&
      thirdPartyList.value.length > 0
    ) {
      await renderThirdPartyChartWhenReady();
    }
  } catch (error) {
    if (seq !== thirdPartyQuerySeq) return;
    if (isThirdPartyTimeoutError(error)) {
      thirdPartyQueryError.value =
        '查询超时。可先缩短时间范围后重试；列表模式下也可减小每页条数。';
    } else {
      message.error('获取数据失败');
    }
    thirdPartyList.value = [];
    thirdPartyTotal.value = 0;
  } finally {
    if (seq === thirdPartyQuerySeq) {
      thirdPartyLoading.value = false;
      thirdPartyInflightKey = '';
    }
  }
}

/** 确保三方图表容器已经可见后再渲染 */
async function renderThirdPartyChartWhenReady() {
  if (!thirdPartyList.value || thirdPartyList.value.length === 0) {
    return;
  }
  // 等待 Modal、v-show 等 DOM 更新完成
  await nextTick();
  await nextTick();
  renderThirdPartyChart();
}

/**
 * 渲染三方聚合图表：平均值主线 + 最高/最低两条辅助线。
 * 数据已由服务端按时间窗聚合，点数有界，因此不再出现全量原始点绘图卡顿。
 */
function renderThirdPartyChart() {
  const rows = thirdPartyList.value;
  if (!rows || rows.length === 0) {
    return;
  }

  const times = rows.map((item) =>
    formatDate(new Date(item.updateTime), 'YYYY-MM-DD HH:mm:ss'),
  );
  const avgValues = rows.map((item) => toNumberOrNull(item.value));
  const maxValues = rows.map((item) =>
    toNumberOrNull(item.maxValue ?? item.value),
  );
  const minValues = rows.map((item) =>
    toNumberOrNull(item.minValue ?? item.value),
  );
  const counts = rows.map((item) => toNumberOrNull(item.sampleCount) ?? 0);
  // 点数较多时隐藏数据点与面积填充，避免渲染压力
  const dense = rows.length > 200;

  renderThirdPartyEcharts({
    title: {
      text: '属性值趋势（按时间窗聚合）',
      left: 'center',
      textStyle: {
        fontSize: 16,
        fontWeight: 'normal',
      },
    },
    legend: {
      top: 40,
      data: ['平均值', '最高值', '最低值'],
    },
    grid: {
      left: 60,
      right: 60,
      bottom: 100,
      top: 110,
      containLabel: true,
    },
    tooltip: {
      trigger: 'axis',
      axisPointer: {
        type: 'cross',
      },
      formatter: (params: any) => {
        const items = Array.isArray(params) ? params : [params];
        if (items.length === 0) return '';
        const idx = items[0].dataIndex;
        const lines = [`${items[0].axisValueLabel ?? times[idx] ?? ''}`];
        items.forEach((item: any) => {
          const raw = item?.value;
          const text =
            raw === null || raw === undefined ? '-' : Number(raw).toFixed(2);
          lines.push(`${item.marker}${item.seriesName}: ${text}`);
        });
        // 样本数为该时间窗内参与聚合的原始记录数，缺失窗口不会出现在结果中（不补 0）
        lines.push(`样本数: ${counts[idx] ?? 0}`);
        return lines.join('<br/>');
      },
    },
    xAxis: {
      type: 'category',
      boundaryGap: false,
      name: '时间',
      nameTextStyle: {
        padding: [10, 0, 0, 0],
      },
      data: times,
    },
    yAxis: {
      type: 'value',
      name: '属性值',
      scale: true, // 最高/最低线跳度较大时不从 0 开始，保证波动可见
      nameTextStyle: {
        padding: [0, 0, 10, 0],
      },
    },
    series: [
      {
        name: '平均值',
        type: 'line',
        smooth: true,
        symbol: dense ? 'none' : 'circle',
        symbolSize: 6,
        lineStyle: {
          width: 2,
          color: '#1890FF',
        },
        itemStyle: {
          color: '#1890FF',
        },
        areaStyle: dense
          ? undefined
          : {
              color: {
                type: 'linear' as const,
                x: 0,
                y: 0,
                x2: 0,
                y2: 1,
                colorStops: [
                  {
                    offset: 0,
                    color: 'rgba(24, 144, 255, 0.3)',
                  },
                  {
                    offset: 1,
                    color: 'rgba(24, 144, 255, 0.05)',
                  },
                ],
              },
            },
        data: avgValues,
      },
      {
        name: '最高值',
        type: 'line',
        smooth: false,
        symbol: 'none',
        lineStyle: {
          width: 1,
          color: '#FF7A45',
          type: 'dashed' as const,
        },
        itemStyle: {
          color: '#FF7A45',
        },
        data: maxValues,
      },
      {
        name: '最低值',
        type: 'line',
        smooth: false,
        symbol: 'none',
        lineStyle: {
          width: 1,
          color: '#52C41A',
          type: 'dashed' as const,
        },
        itemStyle: {
          color: '#52C41A',
        },
        data: minValues,
      },
    ],
    dataZoom: [
      {
        type: 'inside',
        start: 0,
        end: 100,
      },
      {
        type: 'slider',
        height: 30,
        bottom: 20,
      },
    ],
  });
}

/** 打开弹窗 */
async function open(deviceId: number, identifier: string, dataType: string) {
  // ===== 新增：三方设备分流到独立链路（IOT-18），不进入下面原有的全量查询逻辑 =====
  if (isThirdParty.value) {
    await openThirdParty(deviceId, identifier, dataType);
    return;
  }
  // ===== 以下为原有逻辑，逐字未改 =====
  dialogVisible.value = true;
  queryParams.deviceId = deviceId;
  queryParams.identifier = identifier;
  propertyIdentifier.value = identifier;
  thingModelDataType.value = dataType;

  // 重置时间范围为今天（与选择器的 default-range="today" 保持一致）
  dateRange.value = [
    dayjs().format('YYYY-MM-DD'),
    dayjs().format('YYYY-MM-DD'),
  ];

  // 更新查询参数的时间
  queryParams.times = formatDateRangeWithTime(dateRange.value);

  // 如果不支持图表展示，默认使用列表模式
  viewMode.value = canShowChart.value ? 'chart' : 'list';

  // 等待弹窗完全渲染后再获取数据
  await nextTick();
  await nextTick(); // 双重 nextTick 确保 Modal 完全渲染
  await getList();
}

/** 处理时间范围变化 */
function handleDateRangeChange(times?: [Dayjs, Dayjs]) {
  if (!times || times.length !== 2) {
    return;
  }
  dateRange.value = [
    dayjs(times[0]).format('YYYY-MM-DD'),
    dayjs(times[1]).format('YYYY-MM-DD'),
  ];
  // 将选择的日期转换为带时分秒的格式（开始日期 00:00:00，结束日期 23:59:59）
  queryParams.times = formatDateRangeWithTime(dateRange.value);
  getList();
}

/** 刷新数据 */
function handleRefresh() {
  getList();
}

/** 关闭弹窗 */
function handleClose() {
  dialogVisible.value = false;
  list.value = [];
  total.value = 0;
  // ===== 新增：复位三方状态并作废其在飞请求，避免关闭后响应回来又渲染 =====
  resetThirdPartyState();
}

/** 格式化复杂数据类型 */
function formatComplexValue(value: any) {
  if (typeof value === 'object') {
    return JSON.stringify(value);
  }
  return String(value);
}

/** 监听视图模式变化，重新渲染图表 */
watch(viewMode, async (newMode) => {
  if (newMode === 'chart' && canShowChart.value && list.value.length > 0) {
    await renderChartWhenReady();
  }
});

// ==========================================================================================
// 以下为新增：三方设备专属的弹窗与事件处理
// 上方原有的 open / handleDateRangeChange / handleRefresh / handleClose / watch(viewMode)
// 逐字未改；三方模板绑定的是下面这些新函数，原 watch 因三方不写 list 而对三方空转。
// ==========================================================================================

/** 复位三方状态；thirdPartyQuerySeq 自增可作废所有在飞请求 */
function resetThirdPartyState() {
  thirdPartyPageNo.value = 1;
  thirdPartyHasMore.value = false;
  thirdPartyAggregated.value = false;
  thirdPartyIntervalSeconds.value = 0;
  thirdPartyQueryError.value = '';
  thirdPartyList.value = [];
  thirdPartyTotal.value = 0;
  thirdPartyQuerySeq += 1;
  thirdPartyInflightKey = '';
}

/**
 * 打开弹窗（三方设备专用，新增）。
 * 与原有 open() 的关键差异：这里不主动调用查询，而是让时间选择器随
 * thirdPartyOpenToken 重新挂载，由其 onMounted 发出的 change 作为唯一查询触发源。
 * 原实现中「open() 查一次 + 选择器初始化再查一次」的重复请求因此被消除。
 */
async function openThirdParty(
  deviceId: number,
  identifier: string,
  dataType: string,
) {
  dialogVisible.value = true;
  queryParams.deviceId = deviceId;
  queryParams.identifier = identifier;
  propertyIdentifier.value = identifier;
  thingModelDataType.value = dataType;

  // 重置时间范围为今天（与选择器的 default-range="today" 保持一致）
  dateRange.value = [
    dayjs().format('YYYY-MM-DD'),
    dayjs().format('YYYY-MM-DD'),
  ];

  // 更新查询参数的时间
  queryParams.times = formatDateRangeWithTime(dateRange.value);

  // 如果不支持图表展示，默认使用列表模式
  viewMode.value = canShowChart.value ? 'chart' : 'list';

  // 复位上一次查询的残留状态，避免切换属性时展示旧数据
  resetThirdPartyState();

  // 选择器重新挂载后会自动发出一次 change，由它触发唯一的一次查询
  thirdPartyOpenToken.value += 1;

  // 等待弹窗完全渲染
  await nextTick();
  await nextTick();
}

/** 三方：时间范围变化。回到第一页；不强制重查，同参数在飞请求直接复用 */
function handleThirdPartyDateRangeChange(times?: [Dayjs, Dayjs]) {
  if (!times || times.length !== 2) {
    return;
  }
  dateRange.value = [
    dayjs(times[0]).format('YYYY-MM-DD'),
    dayjs(times[1]).format('YYYY-MM-DD'),
  ];
  queryParams.times = formatDateRangeWithTime(dateRange.value);
  thirdPartyPageNo.value = 1;
  getThirdPartyList();
}

/** 三方：刷新。用户显式点击，必须真正重查 */
function handleThirdPartyRefresh() {
  getThirdPartyList(true);
}

/**
 * 三方：切换视图。
 * chart（服务端聚合）与 list（原始记录分页）在后端是两套结果，切换必须重新查询；
 * 用函数而非 watch 是为了避开 openThirdParty 设置 viewMode 时的误触发（否则又会产生重复请求）。
 */
async function handleThirdPartySwitchView(mode: 'chart' | 'list') {
  if (viewMode.value === mode) {
    return;
  }
  viewMode.value = mode;
  thirdPartyPageNo.value = 1;
  await getThirdPartyList(true);
}

/** 三方：上一页 */
function handleThirdPartyPrevPage() {
  if (thirdPartyPageNo.value <= 1 || thirdPartyLoading.value) {
    return;
  }
  thirdPartyPageNo.value -= 1;
  getThirdPartyList(true);
}

/** 三方：下一页。后端按 pageSize+1 探测，仅 hasMore 为真时允许翻页 */
function handleThirdPartyNextPage() {
  if (!thirdPartyHasMore.value || thirdPartyLoading.value) {
    return;
  }
  thirdPartyPageNo.value += 1;
  getThirdPartyList(true);
}

/** 三方：调整每页条数 */
function handleThirdPartyPageSizeChange(value: number) {
  thirdPartyPageSize.value = value;
  thirdPartyPageNo.value = 1;
  getThirdPartyList(true);
}

defineExpose({ open }); // 提供 open 方法，用于打开弹窗
</script>
<template>
  <Modal
    v-model:open="dialogVisible"
    title="查看数据"
    width="1200px"
    @cancel="handleClose"
  >
    <div class="property-history-container">
      <!-- ===== 新增：三方设备（deviceType=3）专属展示区（IOT-18 隔离），非三方设备不渲染 ===== -->
      <template v-if="isThirdParty">
        <!-- 三方工具栏 -->
        <div class="toolbar-wrapper mb-4">
          <Space :size="12" class="w-full" wrap>
            <!-- 时间选择：随 thirdPartyOpenToken 重挂载，其初始化是唯一的查询触发源（避免重复请求） -->
            <div class="flex items-center gap-3">
              <span class="whitespace-nowrap text-sm text-gray-500">
                时间范围
              </span>
              <ShortcutDateRangePicker
                :key="thirdPartyOpenToken"
                show-today
                default-range="today"
                @change="handleThirdPartyDateRangeChange"
              />
            </div>

            <!-- 刷新按钮 -->
            <Button
              :loading="thirdPartyLoading"
              @click="handleThirdPartyRefresh"
            >
              <template #icon>
                <IconifyIcon icon="ant-design:reload-outlined" />
              </template>
              刷新
            </Button>

            <!-- 视图切换：chart 与 list 在后端是两套结果，切换需重新查询 -->
            <SpaceCompact class="ml-auto">
              <Button
                :disabled="!canShowChart"
                :type="viewMode === 'chart' ? 'primary' : 'default'"
                @click="handleThirdPartySwitchView('chart')"
              >
                <template #icon>
                  <IconifyIcon icon="ant-design:line-chart-outlined" />
                </template>
                图表
              </Button>
              <Button
                :type="viewMode === 'list' ? 'primary' : 'default'"
                @click="handleThirdPartySwitchView('list')"
              >
                <template #icon>
                  <IconifyIcon icon="ant-design:table-outlined" />
                </template>
                列表
              </Button>
            </SpaceCompact>
          </Space>

          <!-- 三方数据统计信息 -->
          <div
            v-if="thirdPartyList.length > 0"
            class="mt-3 text-sm text-gray-600"
          >
            <Space :size="16">
              <!-- 聚合点数不等于原始条数，需说明窗口粒度，避免误读 -->
              <span v-if="thirdPartyAggregated">
                共 {{ thirdPartyTotal }} 个聚合点 · 每
                {{ thirdPartyIntervalLabel }} 一个点（已保留最高/最低值）
              </span>
              <span v-else>本页 {{ thirdPartyTotal }} 条数据</span>
              <span v-if="viewMode === 'chart' && canShowChart">
                最大值: {{ thirdPartyMaxValue }} | 最小值:
                {{ thirdPartyMinValue }} | 平均值: {{ thirdPartyAvgValue }}
              </span>
            </Space>
          </div>

          <!-- 查询异常说明：超时时给出可操作建议（全局拦截器已弹提示，此处不重复 toast） -->
          <Alert
            v-if="thirdPartyQueryError"
            class="mt-3"
            :message="thirdPartyQueryError"
            show-icon
            type="warning"
          />
        </div>

        <!-- 三方数据展示区域 -->
        <Spin :delay="200" :spinning="thirdPartyLoading">
          <!-- 图表模式：平均值 + 最高值 + 最低值三条线 -->
          <div v-show="viewMode === 'chart'" class="chart-container">
            <Empty
              v-if="thirdPartyList.length === 0"
              :image="Empty.PRESENTED_IMAGE_SIMPLE"
              class="py-20"
              :description="$t('common.noData')"
            />
            <div v-show="thirdPartyList.length > 0">
              <EchartsUI ref="thirdPartyChartRef" height="500px" />
            </div>
          </div>

          <!-- 表格模式：原始记录分页 -->
          <div v-show="viewMode === 'list'" class="table-container">
            <Table
              :columns="thirdPartyTableColumns"
              :data-source="thirdPartyList"
              :pagination="false"
              :scroll="{ y: 500 }"
              row-key="_rowKey"
              size="small"
            >
              <template #bodyCell="{ column, record }">
                <template v-if="column.key === 'updateTime'">
                  {{ formatDate(new Date(record.updateTime)) }}
                </template>
                <template v-else-if="column.key === 'value'">
                  <Tag v-if="isComplexDataType" color="processing">
                    {{ formatComplexValue(record.value) }}
                  </Tag>
                  <span v-else class="font-medium">{{ record.value }}</span>
                </template>
              </template>
            </Table>

            <!-- 后端不返回总条数（仅按 pageSize+1 探测 hasMore），因此不用 Table 内置分页 -->
            <div class="mt-3 flex flex-wrap items-center justify-end gap-3">
              <span class="text-sm text-gray-500">每页</span>
              <Select
                :value="thirdPartyPageSize"
                :options="[
                  { label: '50 条', value: 50 },
                  { label: '100 条', value: 100 },
                  { label: '200 条', value: 200 },
                ]"
                class="w-28"
                size="small"
                @change="handleThirdPartyPageSizeChange"
              />
              <Button
                :disabled="thirdPartyPageNo <= 1 || thirdPartyLoading"
                size="small"
                @click="handleThirdPartyPrevPage"
              >
                上一页
              </Button>
              <span class="text-sm text-gray-600">
                第 {{ thirdPartyPageNo }} 页
              </span>
              <Button
                :disabled="!thirdPartyHasMore || thirdPartyLoading"
                size="small"
                @click="handleThirdPartyNextPage"
              >
                下一页
              </Button>
            </div>
          </div>
        </Spin>
      </template>

      <!-- 工具栏 -->
      <div v-if="!isThirdParty" class="toolbar-wrapper mb-4">
        <Space :size="12" class="w-full" wrap>
          <!-- 时间选择 -->
          <div class="flex items-center gap-3">
            <span class="whitespace-nowrap text-sm text-gray-500">
              时间范围
            </span>
            <ShortcutDateRangePicker
              show-today
              default-range="today"
              @change="handleDateRangeChange"
            />
          </div>

          <!-- 刷新按钮 -->
          <Button :loading="loading" @click="handleRefresh">
            <template #icon>
              <IconifyIcon icon="ant-design:reload-outlined" />
            </template>
            刷新
          </Button>

          <!-- 视图切换 -->
          <SpaceCompact class="ml-auto">
            <Button
              :disabled="!canShowChart"
              :type="viewMode === 'chart' ? 'primary' : 'default'"
              @click="viewMode = 'chart'"
            >
              <template #icon>
                <IconifyIcon icon="ant-design:line-chart-outlined" />
              </template>
              图表
            </Button>
            <Button
              :type="viewMode === 'list' ? 'primary' : 'default'"
              @click="viewMode = 'list'"
            >
              <template #icon>
                <IconifyIcon icon="ant-design:table-outlined" />
              </template>
              列表
            </Button>
          </SpaceCompact>
        </Space>

        <!-- 数据统计信息 -->
        <div v-if="list.length > 0" class="mt-3 text-sm text-gray-600">
          <Space :size="16">
            <span>共 {{ total }} 条数据</span>
            <span v-if="viewMode === 'chart' && canShowChart">
              最大值: {{ maxValue }} | 最小值: {{ minValue }} | 平均值:
              {{ avgValue }}
            </span>
          </Space>
        </div>
      </div>

      <!-- 数据展示区域 -->
      <Spin v-if="!isThirdParty" :delay="200" :spinning="loading">
        <!-- 图表模式 - 使用 v-show 确保图表组件始终挂载 -->
        <div v-show="viewMode === 'chart'" class="chart-container">
          <Empty
            v-if="list.length === 0"
            :image="Empty.PRESENTED_IMAGE_SIMPLE"
            class="py-20"
            :description="$t('common.noData')"
          />
          <div v-show="list.length > 0">
            <EchartsUI ref="chartRef" height="500px" />
          </div>
        </div>

        <!-- 表格模式 -->
        <div v-show="viewMode === 'list'" class="table-container">
          <Table
            :columns="tableColumns"
            :data-source="list"
            :pagination="false"
            :scroll="{ y: 500 }"
            row-key="_rowKey"
            size="small"
          >
            <template #bodyCell="{ column, record }">
              <template v-if="column.key === 'updateTime'">
                {{ formatDate(new Date(record.updateTime)) }}
              </template>
              <template v-else-if="column.key === 'value'">
                <Tag v-if="isComplexDataType" color="processing">
                  {{ formatComplexValue(record.value) }}
                </Tag>
                <span v-else class="font-medium">{{ record.value }}</span>
              </template>
            </template>
          </Table>
        </div>
      </Spin>
    </div>

    <template #footer>
      <Button @click="handleClose">关闭</Button>
    </template>
  </Modal>
</template>

<style lang="scss" scoped>
.property-history-container {
  max-height: 70vh;
  overflow: auto;

  .toolbar-wrapper {
    padding: 16px;
    background-color: hsl(var(--card) / 90%);
    border: 1px solid hsl(var(--border) / 60%);
    border-radius: 8px;
  }

  .chart-container,
  .table-container {
    padding: 16px;
    background-color: hsl(var(--card) / 100%);
    border: 1px solid hsl(var(--border) / 60%);
    border-radius: 8px;
  }
}
</style>
