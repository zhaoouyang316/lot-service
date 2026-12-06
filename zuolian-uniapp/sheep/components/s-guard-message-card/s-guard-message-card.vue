<template>
  <button v-if="message.peerId != null" class="ss-reset-button family-message-row" hover-class="family-message-pressed" @tap="emit('select', message)">
    <text class="family-message-avatar">{{ message.initial }}</text>
    <view class="family-message-main">
      <view class="family-message-line">
        <text class="family-message-name">{{ message.title }}</text>
        <text v-if="message.time" class="family-message-time">{{ message.time }}</text>
      </view>
      <view class="family-message-line family-message-summary">
        <text class="family-message-preview">{{ message.description }}</text>
        <text v-if="unread" class="family-message-count">{{ message.unreadCount > 99 ? '99+' : message.unreadCount }}</text>
      </view>
    </view>
  </button>
  <view v-else class="guard-message-card" :class="{ 'guard-message-urgent': message.type === '求助' }">
    <uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="18px" @click="emit('select', message)">
      <view class="message-heading">
        <uni-badge :text="unread?1:0" :isDot="true" absolute="rightTop" :offset="[3,3]" :customStyle="{backgroundColor:'#BC6757'}"><view class="message-icon" :class="{ 'message-icon-urgent': message.type === '求助' }">
          <uni-icons :type="message.type === '求助' ? 'help' : message.type === '设备' ? 'notification' : 'chat'" :size="23" :color="message.type === '求助' ? '#A66635' : '#507660'" />
        </view></uni-badge>
        <view class="message-meta"><text class="message-category">{{ message.type === '求助' ? '紧急求助' : message.type === '设备' ? '设备提醒' : '家人互动' }}</text><text class="message-time">{{ message.time }}</text></view>
      </view>
      <text class="message-title">{{ message.title }}</text>
      <text class="message-description">{{ message.description }}</text>
      <view class="message-footer">
        <uni-tag v-if="message.type === '求助'" text="待确认" customStyle="background:#FAF0E5;color:#9E6236;border:none;border-radius:6px;padding:4px 8px;font-size:12px;line-height:18px;" />
        <text v-else class="message-context">{{ message.type === '设备' ? '查看设备记录与提醒详情' : '听听家人的回复' }}</text>
        <view class="message-action"><text>{{ message.type === '求助' ? '查看求助' : '查看详情' }}</text><uni-icons type="right" :size="14" :color="message.type === '求助' ? '#9E6236' : '#6D7D74'" /></view>
      </view>
    </uni-card>
  </view>
</template>

<script setup>
  defineProps({ message: { type: Object, required: true }, unread: { type: Boolean, default: false } });
  const emit = defineEmits(['select']);
</script>

<style lang="scss" scoped>
  .family-message-row { box-sizing: border-box; display: flex; align-items: center; gap: 12px; width: 100%; min-height: 76px; margin: 0 0 8px; padding: 12px; border: 1rpx solid #E3E9E0; border-radius: 14px; background: #FFFFFF; text-align: left; line-height: 1.45; }
  .family-message-pressed { background: #F0F5EF; }
  .family-message-avatar { flex-shrink: 0; width: 44px; height: 44px; border-radius: 14px; background: #E5EFE3; color: #246A54; font-size: 18px; font-weight: 600; line-height: 44px; text-align: center; }
  .family-message-main { flex: 1; min-width: 0; }
  .family-message-line { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
  .family-message-summary { margin-top: 4px; }
  .family-message-name, .family-message-preview { display: block; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .family-message-name { color: #233B32; font-size: 16px; font-weight: 600; }
  .family-message-preview { color: #586E62; font-size: 14px; }
  .family-message-time { flex-shrink: 0; color: #63786D; font-size: 12px; }
  .family-message-count { flex-shrink: 0; min-width: 20px; box-sizing: border-box; padding: 0 5px; border-radius: 10px; background: #A64438; color: #FFFFFF; font-size: 11px; line-height: 20px; text-align: center; }
  .guard-message-card { margin-bottom: 14px; border: 1rpx solid #E3E9E0; border-radius: 18px; overflow: hidden; background: #FFF; box-shadow: 0 3px 14px rgba(35,59,50,.025); }
  .guard-message-urgent { border-color: #E8D4BD; }
  .message-heading { display: flex; align-items: center; }
  .message-icon { width: 38px; height: 38px; border-radius: 12px; background: #EFF4EE; display: flex; align-items: center; justify-content: center; flex-shrink: 0; }
  .message-icon-urgent { background: #FAF0E5; }
  .message-meta { display: flex; align-items: center; justify-content: space-between; flex: 1; margin-left: 10px; }
  .message-category { font-size: 13px; font-weight: 500; color: #6D7D74; }
  .message-time { font-size: 12px; color: #98A198; }
  .message-title { display: block; font-size: 18px; line-height: 27px; font-weight: 600; color: #233B32; margin-top: 14px; }
  .message-description { display: block; font-size: 13px; color: #7A8980; line-height: 22px; margin-top: 6px; }
  .message-footer { display: flex; align-items: center; justify-content: space-between; margin-top: 16px; padding-top: 13px; border-top: 1rpx solid #EFF2ED; }
  .message-context { font-size: 12px; color: #8B9890; }
  .message-action { display: flex; align-items: center; font-size: 12px; color: #6D7D74; margin-left: 8px; flex-shrink: 0; }
  .message-action text { margin-right: 4px; }
  .guard-message-urgent .message-action { color: #9E6236; }
</style>
