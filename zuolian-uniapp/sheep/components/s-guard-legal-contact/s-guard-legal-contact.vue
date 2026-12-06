<template>
  <view class="legal-contact">
    <text class="contact-title">联系我们</text>
    <view v-for="item in guardLegalContacts" :key="item.label" class="contact-row">
      <text class="contact-label">{{ item.label }}</text>
      <text class="contact-value" user-select>{{ item.value }}</text>
    </view>
  </view>
</template>

<script setup>
  import { guardLegalContacts } from '@/sheep/guard/legal';
</script>

<style scoped>
  .legal-contact { margin-top: 24px; padding: 14px; border: 1rpx solid #DDE8DD; border-radius: 12px; background: #F1F7F0; text-align: left; }
  .contact-title { display: block; margin-bottom: 7px; color: #233B32; font-size: 16px; font-weight: 700; }
  .contact-row { display: flex; align-items: flex-start; padding: 6px 0; font-size: 13px; line-height: 21px; }
  .contact-row + .contact-row { border-top: 1rpx solid #DFE9DF; }
  .contact-label { width: 62px; margin-right: 6px; flex-shrink: 0; color: #50695C; }
  .contact-value { flex: 1; min-width: 0; color: #233B32; word-break: break-word; }
</style>
