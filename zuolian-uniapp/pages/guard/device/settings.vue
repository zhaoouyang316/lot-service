<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}" title="设备设置">
    <view class="guard-page"><view class="g-content">
      <view class="demo-banner"><uni-icons type="info" :size="14" color="#8C704D" /><text>演示数据 · 不会提交真实业务</text></view>

      <view class="gs-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="20px">
        <view class="gs-head">
          <view class="gs-device-icon"><uni-icons type="settings" :size="22" color="#246A54" /></view>
          <view class="gs-head-copy"><text class="gs-device-name">{{ name }}</text><text class="gs-device-caption">设备 ID {{ deviceId }}</text></view>
        </view>
      </uni-card></view>

      <view class="gs-section-heading"><text>基础信息</text></view>
      <view class="gs-panel gs-list-panel"><uni-list :border="false">
        <uni-list-item :clickable="true" @click="editName">
          <template #body><view class="gs-field"><text class="gs-field-label">设备名称</text><text class="gs-field-value">{{ name }}<uni-icons type="compose" :size="14" color="#9FAAB3" /></text></view></template>
        </uni-list-item>
        <uni-list-item :clickable="true" @click="pickRoom">
          <template #body><view class="gs-field"><text class="gs-field-label">所在房间</text><text class="gs-field-value">{{ room }}<uni-icons type="right" :size="14" color="#9FAAB3" /></text></view></template>
        </uni-list-item>
      </uni-list></view>

      <view class="gs-section-heading"><text>共享给家人</text><text class="gs-heading-note">成员级 · 可随时撤回</text></view>
      <view class="gs-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="18px">
        <view class="gs-share-row" v-for="m in members" :key="m.id">
          <view class="gs-share-copy">
            <text class="gs-share-name">{{ m.name }} · {{ m.relation }}</text>
            <text class="gs-share-note">{{ m.role === 'NOTIFY_ONLY' ? '仅收通知 · 收不到设备数据' : m.role === 'VIEWER' ? '可看数据 · 共享后可查看本设备' : roleLabels[m.role] }}</text>
          </view>
          <switch :checked="sharedIds.includes(m.id)" :disabled="m.role === 'NOTIFY_ONLY'" color="#246A54" style="transform:scale(.82);" @change="toggleShare(m)" />
        </view>
        <view class="gs-share-note-block"><uni-icons type="info" :size="13" color="#98A198" /><text>共享=授权成员查看/接收通知，不转移设备归属；撤回后 5 秒内断开对方的实时数据。</text></view>
      </uni-card></view>

      <view class="gs-section-heading"><text>服务管理</text></view>
      <view class="gs-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="18px">
        <view class="gs-share-row">
          <view class="gs-share-copy"><text class="gs-share-name">暂停监测服务</text><text class="gs-share-note">软停服：停止数据采集与通知，不解除绑定关系</text></view>
          <switch :checked="suspended" color="#246A54" style="transform:scale(.82);" @change="toggleSuspend" />
        </view>
      </uni-card></view>

      <view class="gs-section-heading"><text>设备处置</text></view>
      <view class="gs-panel gs-list-panel"><uni-list :border="false">
        <uni-list-item :clickable="false" :showArrow="false">
          <template #body>
            <view class="gs-field gs-unbind-field">
              <text class="gs-field-label">解绑设备</text>
              <text class="gs-field-value gs-unbind-value">暂不开放</text>
            </view>
            <text class="gs-unbind-note">解绑将由「家庭负责人移交」替代：如需更换管理人，请联系 李女士（管理员）发起移交。</text>
          </template>
        </uni-list-item>
      </uni-list></view>

      <view class="gs-actions">
        <button class="ss-reset-button gs-primary" @tap="save"><text class="gs-primary-label">保存设置</text></button>
      </view>
      <text class="gs-footer-note">演示：保存不会提交任何真实变更；成员级共享首版后端不建表，仅演示交互形态。</text>
    </view></view>
  </s-layout>
</template>
<script>
  import { householdState, roleLabels } from '@/sheep/guard/household';
  import { guardNotice } from '@/sheep/guard/demo';
  const ROOMS = ['客厅', '卧室', '浴室', '书房', '厨房', '随身'];
  export default {
    data() {
      return {
        deviceId: '', name: '智能睡测仪', room: '卧室',
        sharedIds: ['m1', 'm2', 'm3'],
        suspended: false,
      };
    },
    onLoad(query) {
      this.deviceId = query?.id || '';
      if (query?.name) this.name = query.name;
      if (query?.room) this.room = query.room;
    },
    computed: {
      members() { return householdState.members.filter(m => m.status === 'ACTIVE'); },
      roleLabels() { return roleLabels; },
    },
    methods: {
      notice: guardNotice,
      editName() {
        uni.showModal({
          title: '修改设备名称', editable: true, placeholderText: this.name,
          success: ({ confirm, content }) => { if (confirm && String(content || '').trim()) this.name = String(content).trim(); },
        });
      },
      pickRoom() {
        uni.showActionSheet({
          itemList: ROOMS,
          success: ({ tapIndex }) => { this.room = ROOMS[tapIndex]; },
        });
      },
      toggleShare(member) {
        if (member.role === 'NOTIFY_ONLY') { guardNotice('不能共享给仅收通知成员', '「' + member.name + '」是仅收通知角色，看不到设备数据；如需查看，请先把角色调整为「可看数据」。'); return; }
        const index = this.sharedIds.indexOf(member.id);
        if (index >= 0) this.sharedIds.splice(index, 1);
        else this.sharedIds.push(member.id);
      },
      toggleSuspend() { this.suspended = !this.suspended; },
      save() { uni.showToast({ title: '演示：设置未提交', icon: 'none' }); },
    },
  };
</script>
<style lang="scss">
  @import "@/sheep/guard/styles/page.scss";
  .demo-banner{display:flex;align-items:center;gap:7px;background:#FAF3E7;border:1rpx solid #E8D9BC;border-radius:12px;padding:9px 13px;margin-bottom:12px;}
  .demo-banner text{color:#8C704D;font-size:12px;line-height:18px;}
  .gs-panel{background:#FFFFFF;border:1rpx solid #E3E9E0;border-radius:20px;overflow:hidden;box-shadow:0 3px 14px rgba(35,59,50,.02);margin-bottom:4px;}
  .gs-list-panel{padding:4px 6px;}
  .gs-head{display:flex;align-items:center;gap:13px;}
  .gs-device-icon{width:46px;height:46px;border-radius:14px;background:#EAF1E8;display:flex;align-items:center;justify-content:center;flex-shrink:0;}
  .gs-head-copy{flex:1;min-width:0;}
  .gs-device-name{display:block;font-size:19px;font-weight:600;color:#233B32;line-height:27px;}
  .gs-device-caption{display:block;font-size:12px;color:#98A198;margin-top:3px;}
  .gs-section-heading{display:flex;align-items:baseline;justify-content:space-between;padding:20px 3px 12px;font-size:14px;line-height:22px;font-weight:600;color:#536B5B;}
  .gs-heading-note{font-size:11px;color:#98A198;font-weight:400;}
  .gs-field{display:flex;align-items:center;justify-content:space-between;gap:12px;padding:10px 8px;}
  .gs-field-label{font-size:15px;color:#233B32;line-height:22px;}
  .gs-field-value{display:flex;align-items:center;gap:6px;font-size:15px;color:#246A54;font-weight:500;line-height:22px;}
  .gs-share-row{display:flex;align-items:center;justify-content:space-between;gap:12px;padding:11px 0;border-bottom:1rpx solid #EDF0F3;}
  .gs-share-row:last-of-type{border-bottom:0;}
  .gs-share-copy{flex:1;min-width:0;}
  .gs-share-name{display:block;font-size:15px;font-weight:500;color:#233B32;line-height:22px;}
  .gs-share-note{display:block;font-size:12px;color:#6D7D74;line-height:18px;margin-top:2px;}
  .gs-share-note-block{display:flex;align-items:flex-start;gap:6px;margin-top:12px;background:#F4F6F2;border-radius:10px;padding:9px 11px;}
  .gs-share-note-block text{color:#7A8980;font-size:11px;line-height:17px;}
  .gs-unbind-field{padding-bottom:4px;}
  .gs-unbind-value{color:#98A198;font-weight:400;}
  .gs-unbind-note{display:block;color:#98A198;font-size:11px;line-height:18px;padding:0 8px 10px;}
  .gs-actions{margin-top:22px;}
  .gs-primary{display:flex;align-items:center;justify-content:center;width:100%;min-height:52px;padding:14px 18px;border-radius:14px;line-height:24px;background:#246A54;color:#FFFFFF;}
  .gs-primary-label{font-size:16px;line-height:24px;font-weight:500;}
  .gs-footer-note{display:block;color:#98A198;font-size:11px;line-height:19px;margin-top:16px;text-align:center;}
</style>
