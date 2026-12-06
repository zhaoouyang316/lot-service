<script lang="ts" setup>
import type { Dayjs } from 'dayjs';

import { computed, onMounted, ref } from 'vue';

import { DateRangePicker, Radio, RadioGroup } from 'antdv-next';
import dayjs from 'dayjs';

import { $t } from '#/locales';
import { getRangePickerDefaultProps } from '#/utils/rangePickerProps';

/** 快捷日期范围选择组件 */
defineOptions({ name: 'ShortcutDateRangePicker' });

const props = withDefaults(
  defineProps<{ defaultRange?: string; showToday?: boolean }>(),
  {
    defaultRange: 'last7Days',
    showToday: false,
  },
);

const emits = defineEmits<{
  change: [times: [Dayjs, Dayjs]];
}>();

const times = ref<[Dayjs, Dayjs]>(); // 日期范围

const rangePickerProps = getRangePickerDefaultProps();
/** 快捷项：endOffset 为结束时间距今天的天数（1=昨天末尾，与既有行为一致；0=今天末尾） */
const timeRangeOptions = computed(() => {
  const options = [
    {
      label: $t('utils.rangePicker.yesterday'),
      value: 'yesterday',
      days: 1,
      endOffset: 1,
    },
    {
      label: $t('utils.rangePicker.last7Days'),
      value: 'last7Days',
      days: 7,
      endOffset: 1,
    },
    {
      label: $t('utils.rangePicker.last30Days'),
      value: 'last30Days',
      days: 30,
      endOffset: 1,
    },
  ];
  // 仅在调用方显式开启时新增「今天」快捷项；默认关闭，既有调用方零变化
  if (props.showToday) {
    options.unshift({
      label: $t('utils.rangePicker.today'),
      value: 'today',
      days: 0,
      endOffset: 0,
    });
  }
  return options;
});
const timeRangeType = ref(props.defaultRange); // 默认选中项由 defaultRange 决定

/** 设置时间范围 */
function setTimes() {
  const selectedOption = timeRangeOptions.value.find(
    (option) => option.value === timeRangeType.value,
  );
  if (selectedOption) {
    // endOffset 缺省为 1，保持既有「截止到昨天末尾」的行为不变
    const endOffset = selectedOption.endOffset ?? 1;
    times.value = [
      dayjs().subtract(selectedOption.days, 'day').startOf('day'),
      dayjs().subtract(endOffset, 'day').endOf('day'),
    ];
  }
}

/** 快捷日期单选按钮选中 */
async function handleShortcutDaysChange() {
  // 设置时间范围
  setTimes();
  // 触发时间范围选中事件
  emitDateRangePicker();
}

/** 日期范围改变 */
function handleDateRangeChange() {
  emitDateRangePicker();
}

/** 触发时间范围选中事件 */
function emitDateRangePicker() {
  if (times.value && times.value.length === 2) {
    emits('change', times.value);
  }
}

/** 初始化 */
onMounted(() => {
  handleShortcutDaysChange();
});
</script>

<template>
  <div class="flex items-center gap-2">
    <RadioGroup
      v-model:value="timeRangeType"
      @change="handleShortcutDaysChange"
    >
      <Radio
        v-for="option in timeRangeOptions"
        :key="option.value"
        :value="option.value"
      >
        {{ option.label }}
      </Radio>
    </RadioGroup>
    <DateRangePicker
      v-model:value="times"
      :format="rangePickerProps.format"
      :placeholder="rangePickerProps.placeholder"
      :presets="rangePickerProps.presets"
      class="!w-full !max-w-96"
      @change="handleDateRangeChange"
    />
    <slot></slot>
  </div>
</template>
