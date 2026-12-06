<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}" title="家庭与成员">
    <view class="guard-page"><view class="g-content">
      <view class="demo-banner"><uni-icons type="info" :size="14" color="#8C704D" /><text>演示数据 · 不会提交真实业务</text></view>

      <view class="demo-role-bar">
        <text class="demo-role-title">以谁的身份查看：</text>
        <scroll-view scroll-x class="demo-role-scroll"><view class="demo-role-row">
          <button v-for="m in members" :key="m.id" class="ss-reset-button demo-role-chip" :class="{ 'demo-role-chip-active': m.id === currentMemberId }" @tap="switchMember(m.id)">
            <text>{{ m.relation }}·{{ roleLabels[m.role] }}</text>
          </button>
        </view></scroll-view>
      </view>

      <view class="gf-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="20px">
        <view class="gf-family-head">
          <view class="gf-family-icon"><uni-icons type="home" :size="24" color="#246A54" /></view>
          <view class="gf-family-copy"><text class="gf-family-name">{{ family.name }}</text><text class="gf-family-caption">{{ members.length }}/{{ family.memberLimit }} 位成员 · 守护对象 {{ elders.length }} 位</text></view>
          <view class="gf-family-owner" v-if="isOwner"><uni-icons type="medal" :size="14" color="#246A54" /><text>家庭负责人</text></view>
        </view>
        <view v-if="!canManage" class="gf-permission-hint"><uni-icons type="locked" :size="14" color="#8C704D" /><text>仅管理员可管理成员，可联系 李女士（管理员）</text></view>
      </uni-card></view>

      <view class="gf-section-heading"><text>家庭成员</text><text class="gf-heading-note">上限 {{ family.memberLimit }} 人（档位可配）</text></view>
      <view class="gf-panel gf-list-panel"><uni-list :border="false">
        <uni-list-item v-for="m in members" :key="m.id" :clickable="true" @click="openMember(m)">
          <template #header><view class="gf-avatar" :class="{ 'gf-avatar-notify': m.role === 'NOTIFY_ONLY' }">{{ m.name.slice(0, 1) }}</view></template>
          <template #body>
            <view class="gf-member-copy">
              <view class="gf-member-title-row">
                <text class="gf-member-name">{{ m.name }}</text>
                <text class="gf-member-relation">{{ m.relation }}</text>
                <view class="gf-role-tag" :class="'gf-role-tag-' + m.role.toLowerCase()"><text>{{ roleLabels[m.role] }}</text></view>
                <view v-if="m.isPayer" class="gf-payer-tag"><text>付费</text></view>
              </view>
              <text class="gf-member-note">{{ m.role === 'OWNER' ? '家庭负责人 · ' + roleHints[m.role] : roleHints[m.role] }}</text>
              <text class="gf-member-joined">{{ formatJoined(m.joinedAt) }}</text>
            </view>
          </template>
        </uni-list-item>
      </uni-list></view>

      <view class="gf-section-heading"><text>守护对象（使用人）</text><text class="gf-heading-note">不占成员位</text></view>
      <view class="gf-panel gf-list-panel"><uni-list :border="false">
        <uni-list-item v-for="e in elders" :key="e.id" :clickable="true" :showArrow="true" @click="go('family/elder', { id: e.id })">
          <template #header><view class="gf-avatar gf-avatar-elder">{{ e.name.slice(0, 1) }}</view></template>
          <template #body>
            <view class="gf-member-copy">
              <view class="gf-member-title-row"><text class="gf-member-name">{{ e.name }}</text><text class="gf-member-relation">{{ e.callName }}</text></view>
              <view class="gf-scope-status-row">
                <view v-for="s in e.scopes" :key="s.code" class="gf-scope-chip" :class="'gf-scope-chip-' + s.status.toLowerCase()"><text>{{ scopeLabels[s.code] }}</text></view>
              </view>
            </view>
          </template>
        </uni-list-item>
      </uni-list></view>

      <view class="gf-actions">
        <button class="ss-reset-button gf-primary" :disabled="!canManage" @tap="invite"><uni-icons type="plus" :size="20" :color="canManage ? '#FFFFFF' : '#9FAAB3'" /><text class="gf-primary-label">{{ canManage ? '邀请成员' : '邀请成员（仅管理员）' }}</text></button>
        <button v-if="isOwner" class="ss-reset-button gf-secondary" @tap="transfer"><uni-icons type="redo" :size="18" color="#246A54" /><text class="gf-secondary-label">移交家庭负责人</text></button>
        <button v-else class="ss-reset-button gf-secondary gf-secondary-muted" @tap="leave"><text class="gf-secondary-label">退出家庭</text></button>
      </view>
      <button class="ss-reset-button gf-onboarding-link" @tap="go('family/onboarding')"><uni-icons type="plus" :size="14" color="#6D7D74" /><text>新家庭建档 / 加入其他家庭（G02 演示）</text></button>
      <text class="gf-footer-note">成员管理由管理员直接操作，不需要老人确认；老人会收到一条知情通知。</text>
    </view></view>
  </s-layout>
</template>
<script>
  import { goGuard, guardNotice } from '@/sheep/guard/demo';
  import { householdState, roleLabels, roleHints, scopeLabels, switchMember, canManageMembers, isOwner, currentMember, changeRole, removeMember, formatJoined } from '@/sheep/guard/household';
  export default {
    data() { return { guardNotice }; },
    computed: {
      household() { return householdState; },
      family() { return householdState.family; },
      members() { return householdState.members; },
      elders() { return householdState.elders; },
      currentMemberId() { return householdState.currentMemberId; },
      canManage() { return canManageMembers(); },
      isOwner() { return isOwner(); },
      roleLabels() { return roleLabels; },
      scopeLabels() { return scopeLabels; },
    },
    methods: {
      go: goGuard,
      switchMember,
      formatJoined,
      openMember(member) {
        if (member.role === 'OWNER') { guardNotice('家庭负责人不可移除', '家庭负责人是家庭的唯一锚点，不能被移除；如需更换，请由本人发起「移交」。'); return; }
        if (!this.canManage) { guardNotice('仅管理员可管理成员', '可联系 李女士（管理员）调整成员角色或移除成员。'); return; }
        uni.showActionSheet({
          itemList: ['调整角色', '移除成员'],
          success: ({ tapIndex }) => {
            if (tapIndex === 0) this.pickRole(member);
            if (tapIndex === 1) this.confirmRemove(member);
          },
        });
      },
      pickRole(member) {
        uni.showActionSheet({
          itemList: ['可看数据', '仅收通知', '管理员'],
          success: ({ tapIndex }) => {
            const next = ['VIEWER', 'NOTIFY_ONLY', 'ADMIN'][tapIndex];
            if (changeRole(member.id, next)) uni.showToast({ title: '演示：已调整 ' + member.name + ' 的角色', icon: 'none' });
          },
        });
      },
      confirmRemove(member) {
        uni.showModal({
          title: '移除 ' + member.name,
          content: '移除后 TA 将立即失去本家庭设备的查看与通知权限（WebSocket 5 秒内断开）。如 TA 有未接手的求助事件，需先转移接手人。确认移除？',
          confirmText: '移除',
          confirmColor: '#B4552D',
          success: ({ confirm }) => {
            if (!confirm) return;
            if (removeMember(member.id)) uni.showToast({ title: '演示：已移除 ' + member.name, icon: 'none' });
          },
        });
      },
      invite() { if (this.canManage) goGuard('family/invite'); },
      transfer() {
        const targets = this.members.filter(m => m.role !== 'OWNER');
        if (!targets.length) return;
        uni.showActionSheet({
          itemList: targets.map(m => m.name + '（' + roleLabels[m.role] + '）'),
          success: ({ tapIndex }) => {
            const target = targets[tapIndex];
            guardNotice('移交邀请已发出（演示）', '移交需要「' + target.name + '」接受后才生效：对方确认后升为家庭负责人，你降为管理员；家庭始终至少保留一名负责人。');
          },
        });
      },
      leave() {
        const admins = this.members.filter(m => m.role === 'OWNER' || m.role === 'ADMIN');
        if (admins.length <= 1) { guardNotice('暂不能退出', '你是本家庭唯一的管理员，退出前需先把家庭负责人移交给其他成员。'); return; }
        uni.showModal({ title: '退出家庭', content: '退出后将失去本家庭设备与消息的访问权限，历史记录保留。确认退出？', confirmText: '退出', confirmColor: '#B4552D', success: () => {} });
      },
    },
  };
</script>
<style lang="scss">
  @import "@/sheep/guard/styles/page.scss";
  .g-content{padding-bottom:calc(40px + env(safe-area-inset-bottom));}
  .demo-banner{display:flex;align-items:center;gap:7px;background:#FAF3E7;border:1rpx solid #E8D9BC;border-radius:12px;padding:9px 13px;margin-bottom:12px;}
  .demo-banner text{color:#8C704D;font-size:12px;line-height:18px;}
  .demo-role-bar{background:#FFFFFF;border:1rpx solid #E3E9E0;border-radius:12px;padding:10px 13px;margin-bottom:14px;}
  .demo-role-title{display:block;color:#6D7D74;font-size:12px;line-height:20px;margin-bottom:6px;}
  .demo-role-scroll{width:100%;white-space:nowrap;}
  .demo-role-row{display:inline-flex;gap:8px;}
  .demo-role-chip{display:inline-flex;align-items:center;padding:6px 13px;border:1rpx solid #E3E9E0;border-radius:999px;background:#F6F7F3;color:#6D7D74;font-size:12px;line-height:18px;min-height:32px;}
  .demo-role-chip-active{background:#EAF1E8;color:#246A54;border-color:#9FBEAA;font-weight:600;}
  .gf-panel{background:#FFFFFF;border:1rpx solid #E3E9E0;border-radius:20px;overflow:hidden;box-shadow:0 3px 14px rgba(35,59,50,.02);margin-bottom:4px;}
  .gf-list-panel{margin-bottom:4px;}
  .gf-family-head{display:flex;align-items:center;gap:13px;}
  .gf-family-icon{width:46px;height:46px;border-radius:14px;background:#EAF1E8;display:flex;align-items:center;justify-content:center;flex-shrink:0;}
  .gf-family-copy{flex:1;min-width:0;}
  .gf-family-name{display:block;font-size:20px;font-weight:600;color:#233B32;line-height:28px;}
  .gf-family-caption{display:block;font-size:13px;color:#6D7D74;margin-top:3px;}
  .gf-family-owner{display:flex;align-items:center;gap:4px;background:#EAF1E8;color:#246A54;border-radius:999px;padding:4px 10px;font-size:12px;flex-shrink:0;}
  .gf-permission-hint{display:flex;align-items:center;gap:7px;background:#FAF3E7;border-radius:10px;padding:10px 12px;margin-top:16px;}
  .gf-permission-hint text{color:#8C704D;font-size:12px;line-height:18px;}
  .gf-section-heading{display:flex;align-items:baseline;justify-content:space-between;padding:22px 3px 12px;font-size:14px;line-height:22px;font-weight:600;color:#536B5B;}
  .gf-heading-note{font-size:11px;color:#98A198;font-weight:400;}
  .gf-avatar{width:46px;height:46px;border-radius:50%;background:#E8F1E9;color:#246A54;font-size:18px;font-weight:600;display:flex;align-items:center;justify-content:center;flex-shrink:0;}
  .gf-avatar-notify{background:#F0F1EE;color:#7A8980;}
  .gf-avatar-elder{background:#F2EFE7;color:#8C704D;}
  .gf-member-copy{flex:1;min-width:0;padding-right:6px;}
  .gf-member-title-row{display:flex;align-items:center;gap:7px;flex-wrap:wrap;}
  .gf-member-name{font-size:16px;font-weight:600;color:#233B32;}
  .gf-member-relation{font-size:13px;color:#6D7D74;}
  .gf-role-tag{background:#EEF2EC;color:#6D7D74;border-radius:6px;padding:2px 7px;font-size:11px;line-height:17px;}
  .gf-role-tag-owner{background:#EAF1E8;color:#246A54;}
  .gf-role-tag-admin{background:#EAF1E8;color:#246A54;}
  .gf-role-tag-viewer{background:#EEF2EC;color:#6D7D74;}
  .gf-role-tag-notify_only{background:#F2F4F1;color:#98A198;}
  .gf-payer-tag{background:#FAF0E5;color:#9E6236;border-radius:6px;padding:2px 7px;font-size:11px;line-height:17px;}
  .gf-member-note{display:block;font-size:12px;color:#6D7D74;line-height:19px;margin-top:4px;}
  .gf-member-joined{display:block;font-size:11px;color:#98A198;line-height:17px;margin-top:2px;}
  .gf-scope-status-row{display:flex;gap:6px;flex-wrap:wrap;margin-top:7px;}
  .gf-scope-chip{border-radius:6px;padding:2px 7px;font-size:11px;line-height:17px;background:#EEF2EC;color:#6D7D74;}
  .gf-scope-chip-granted{background:#EAF1E8;color:#246A54;}
  .gf-scope-chip-pending{background:#FAF3E7;color:#8C704D;}
  .gf-scope-chip-revoked{background:#F2F4F1;color:#98A198;text-decoration:line-through;}
  .gf-actions{margin-top:22px;}
  .gf-primary{display:flex;align-items:center;justify-content:center;width:100%;min-height:52px;padding:14px 18px;border-radius:14px;line-height:24px;background:#246A54;color:#FFFFFF;}
  .gf-primary[disabled]{background:#E4E8E4;}
  .gf-primary-label{font-size:16px;line-height:24px;font-weight:500;margin-left:9px;white-space:nowrap;}
  .gf-secondary{display:flex;align-items:center;justify-content:center;width:100%;min-height:48px;margin-top:12px;padding:12px 16px;border:1rpx solid #D1DFD1;border-radius:14px;line-height:22px;background:#FFFFFF;color:#246A54;}
  .gf-secondary-muted{color:#6D7D74;border-color:#E3E9E0;}
  .gf-secondary-label{font-size:15px;line-height:22px;margin-left:7px;}
  .gf-onboarding-link{display:flex;align-items:center;justify-content:center;gap:6px;min-height:44px;margin-top:14px;color:#6D7D74;font-size:13px;}
  .gf-footer-note{display:block;color:#98A198;font-size:11px;line-height:19px;margin-top:16px;text-align:center;}
</style>
