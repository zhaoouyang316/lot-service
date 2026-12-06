<script setup lang="ts">
import { computed } from 'vue';

import { Tag, Tooltip } from 'antdv-next';
const props = defineProps<{
  value?: {
    communicationLevel?: string;
    communicationLabel?: string;
    communicationGapSeconds?: string;
    lastTelemetryAt?: string;
  };
}>();
const colors: Record<string, string> = {
  normal: 'green',
  waiting: 'blue',
  delayed: 'gold',
  abnormal: 'orange',
  timeout: 'red',
  unknown: 'orange',
  inactive: 'default',
};
const color = computed(
  () => colors[props.value?.communicationLevel || 'unknown'],
);
const tip = computed(
  () =>
    `${props.value?.communicationGapSeconds ? `本轮有效消息间隔 ${props.value.communicationGapSeconds} 秒。` : ''}仅监测期间按10/30/60秒分级；通信超时不代表设备断电。`,
);
</script>
<template>
  <Tooltip :title="tip">
<Tag :color="color">
{{
      value?.communicationLabel || '状态未获取'
    }}
</Tag>
</Tooltip>
</template>
