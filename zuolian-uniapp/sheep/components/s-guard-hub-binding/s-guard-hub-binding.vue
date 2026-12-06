<template>
  <su-popup :show="show" type="bottom" :round="24" backgroundColor="#FFFFFF"
    :is-mask-click="!binding" @close="close">
    <view class="hub-sheet">
      <view class="hub-heading">
        <text class="hub-sheet-title">{{ subject?.name || '守护对象' }}</text>
        <button class="ss-reset-button hub-close" :disabled="binding" aria-label="关闭主控设置" @tap="close">
          <uni-icons type="closeempty" :size="22" color="#6D7D74" />
        </button>
      </view>
      <text class="hub-sheet-state">{{ subject?.hubDeviceId ? '当前主控设备ID：' + subject.hubDeviceId : '还未绑定主控设备' }}</text>
      <view class="hub-input-row">
        <view class="hub-input">
          <uni-easyinput v-model="serial" placeholder="主控设备编号（扫码或输入）" :maxlength="64"
            placeholder-style="color: #586E62; font-size: 15px;" :input-border="false"
            :disabled="binding" primary-color="#246A54" @confirm="bind" />
        </view>
        <!-- #ifndef H5 -->
        <button class="ss-reset-button hub-scan-btn" :disabled="binding" aria-label="扫描主控设备编号" @tap="scan">
          <uni-icons type="scan" :size="20" color="#246A54" />
        </button>
        <!-- #endif -->
      </view>
      <button class="ss-reset-button hub-bind-btn" :disabled="binding || !serial.trim()" :loading="binding" @tap="bind">
        {{ binding ? '正在保存…' : subject?.hubDeviceId ? '确认修改' : '绑定主控设备' }}
      </button>
    </view>
  </su-popup>
</template>
<script>
  import { DeviceApi } from '@/sheep/guard/devices';
  export default {
    props: { show: { type: Boolean, default: false }, subject: { type: Object, default: null } },
    emits: ['close', 'bound'],
    data() { return { serial: '', binding: false }; },
    watch: { show(value) { if (value) this.serial = ''; } },
    methods: {
      close() { if (!this.binding) this.$emit('close'); },
      scan() {
        if (this.binding) return;
        if (typeof uni.scanCode !== 'function') return uni.showToast({ title: '请手动输入主控设备编号', icon: 'none' });
        uni.scanCode({ scanType: ['qrCode', 'barCode'], success: result => {
          const text = String(result.result || '').trim();
          if (!text || text.length > 64) return uni.showToast({ title: '未识别到设备编号，请手动输入', icon: 'none' });
          if (this.show) this.serial = text;
        }, fail: error => {
          if (!/cancel/i.test(error?.errMsg || '')) uni.showToast({ title: '扫码未成功，请手动输入', icon: 'none' });
        } });
      },
      async bind() {
        if (this.binding || !this.show || !this.subject?.id) return;
        const serial = String(this.serial || '').trim().replace(/^s\/n\s*[:：]?\s*/i, '');
        if (!serial) return uni.showToast({ title: '请输入主控设备编号', icon: 'none' });
        const subjectId = this.subject.id;
        this.binding = true;
        try {
          const result = await DeviceApi.bindSubjectHub(subjectId, serial);
          if (!this.show || this.subject?.id !== subjectId) return;
          this.$emit('bound', { subjectId, hubDeviceId: result?.hubDeviceId ?? null });
          this.$emit('close');
          uni.showToast({ title: '主控设置已保存', icon: 'success' });
        } catch (error) {
          if (this.show) uni.showToast({ title: error.message || '主控设置失败', icon: 'none' });
        } finally { this.binding = false; }
      },
    },
  };
</script>
<style lang="scss" scoped>
  .hub-sheet { box-sizing: border-box; max-width: 480px; margin: 0 auto; padding: 16px 20px calc(20px + env(safe-area-inset-bottom)); color: #233B32; }
  .hub-heading { display: flex; align-items: center; justify-content: space-between; }
  .hub-sheet-title { display: block; font-size: 20px; font-weight: 700; }
  .hub-sheet .hub-close { display: flex; align-items: center; justify-content: center; width: 44px; height: 44px; margin: 0 -8px 0 0; padding: 0; background: transparent; }
  .hub-sheet-state { display: block; margin: 6px 0 14px; color: #6D7D74; font-size: 13px; word-break: break-all; }
  .hub-input-row { display: flex; align-items: stretch; }
  .hub-input { display: flex; flex-direction: column; justify-content: center; flex: 1; min-width: 0; box-sizing: border-box; min-height: 52px; padding: 0 11px; border: 1px solid #7E9687; border-radius: 12px; background: #F3F7F2; }
  .hub-sheet .hub-scan-btn { display: flex; align-items: center; justify-content: center; flex-shrink: 0; min-width: 52px; margin: 0 0 0 8px; padding: 0; border: 1px solid #B4CABA; border-radius: 12px; background: #E8F0E9; }
  .hub-sheet .hub-bind-btn { display: flex; align-items: center; justify-content: center; width: 100%; min-height: 52px; margin: 14px 0 0; padding: 10px 14px; border-radius: 12px; background: #205F4B; color: #FFF; font-size: 17px; font-weight: 700; line-height: 1.5; }
  .hub-sheet button::after { border: 0; }
  .hub-sheet button[disabled] { opacity: .6; }
</style>
