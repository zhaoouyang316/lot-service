<template>
  <view class="guard-device-card">
    <uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="14px 16px" @click="emit('select', device)">
      <view class="device-heading">
        <view class="device-icon"><image :src="'/static/guard/icons/' + device.icon + '.png'" mode="aspectFit" class="device-icon-image" /></view>
        <view class="device-identity">
          <text class="device-name">{{ device.name }}</text>
          <view class="device-metadata"><text class="device-location">{{ device.subject }} · {{ device.room }}</text><view class="device-status" :class="{'device-status-offline':!device.online}"><view class="device-status-dot" /><text>{{device.stateText || (device.online?'在线':'离线')}}</text></view></view>
        </view>
      </view>
      <!-- 云帆跌倒雷达状态摘要（2026-11-24 设计 02）：正常=状态胶囊+活动量；告警=红/橙胶囊整行替换 -->
      <view v-if="device.isYunfan" class="device-yun-summary">
        <template v-if="alertText">
          <view class="device-yun-alert" :class="'device-yun-alert-' + alertLevel">{{ alertText }}</view>
        </template>
        <template v-else>
          <view class="device-yun-state">{{ presenceText }}</view>
          <text v-if="device.activity !== null && device.activity !== undefined" class="device-yun-movement">活动量 {{ device.activity }}</text>
        </template>
      </view>
      <view class="device-bottom"><view class="device-tags">
        <view class="device-tag"><uni-tag :text="device.vendor" customStyle="background:#EAF2EC;color:#3F725D;border:none;border-radius:5px;padding:3px 6px;font-size:11px;line-height:16px;" /></view>
        <view class="device-tag"><uni-tag :text="device.source" customStyle="background:#F2F4F1;color:#6D7D74;border:none;border-radius:5px;padding:3px 6px;font-size:11px;line-height:16px;" /></view>
        <view class="device-tag"><uni-tag :text="device.topology" customStyle="background:#F2F4F1;color:#6D7D74;border:none;border-radius:5px;padding:3px 6px;font-size:11px;line-height:16px;" /></view>
      </view><text class="device-updated">上报 {{device.updated}}</text></view>
    </uni-card>
  </view>
</template>
<script setup>
  import { yunfanPresenceText, yunfanAlertText, yunfanAlertLevel } from '@/sheep/guard/devices';
  import { computed } from 'vue';

  const props = defineProps({device:{type:Object,required:true}});
  const emit = defineEmits(['select']);
  const presenceText = computed(() => yunfanPresenceText(props.device));
  const alertText = computed(() => yunfanAlertText(props.device));
  const alertLevel = computed(() => yunfanAlertLevel(props.device) || 'resident');
</script>
<style lang="scss" scoped>
  .guard-device-card{margin-bottom:10px;border:1rpx solid #E3E9E0;border-radius:16px;overflow:hidden;background:#FFFFFF;}
  .device-heading{display:flex;align-items:flex-start;}
  .device-icon{width:42px;height:42px;border-radius:12px;background:#EFF4EE;display:flex;align-items:center;justify-content:center;flex-shrink:0;}
  .device-icon-image{width:26px;height:26px;}
  .device-identity{flex:1;min-width:0;margin-left:10px;}
  .device-name{display:block;color:#233B32;font-size:17px;line-height:24px;font-weight:600;overflow:hidden;white-space:nowrap;text-overflow:ellipsis;}
  .device-metadata{display:flex;align-items:center;flex-wrap:wrap;margin-top:4px;}
  .device-location{font-size:12px;color:#7A8980;line-height:18px;}
  .device-status{display:flex;align-items:center;margin-left:9px;font-size:11px;line-height:18px;color:#507660;white-space:nowrap;}
  .device-status-dot{width:4px;height:4px;border-radius:50%;background:#5C9777;margin-right:4px;}
  .device-status-offline{color:#8C9690;}
  .device-status-offline .device-status-dot{background:#A5AEA8;}
  /* 云帆状态摘要行（设计 02） */
  .device-yun-summary{display:flex;align-items:center;gap:8px;margin-top:10px;flex-wrap:wrap;}
  .device-yun-state{padding:3px 9px;border-radius:8px;background:#EAF2EC;color:#3F725D;font-size:12px;line-height:18px;}
  .device-yun-movement{color:#7A8980;font-size:11px;line-height:18px;}
  .device-yun-alert{padding:3px 9px;border-radius:8px;font-size:12px;line-height:18px;font-weight:600;}
  .device-yun-alert-fall,.device-yun-alert-help{background:#FDECEA;color:#B03A2E;}
  .device-yun-alert-resident{background:#FBF2E4;color:#B07A2E;}
  .device-bottom{display:flex;align-items:flex-end;margin-top:10px;}
  .device-tags{display:flex;flex-wrap:wrap;flex:1;min-width:0;margin-bottom:-4px;}
  .device-updated{flex-shrink:0;margin-left:8px;font-size:10px;line-height:18px;color:#9AA49C;white-space:nowrap;}
  .device-tag{margin-right:6px;margin-bottom:4px;}
</style>
