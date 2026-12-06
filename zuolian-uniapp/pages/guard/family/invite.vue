<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}" title="邀请成员">
    <view class="guard-page"><view class="g-content">
      <view class="demo-banner"><uni-icons type="info" :size="14" color="#8C704D" /><text>演示数据 · 不会提交真实业务</text></view>

      <template v-if="!invite">
        <view class="gi-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="20px">
          <text class="gi-card-title">TA 的家庭角色</text>
          <text class="gi-card-note">默认「可看数据」：进来就能看到爸妈的情况，不至于以为产品坏了。</text>
          <view class="gi-role-options">
            <button v-for="option in roleOptions" :key="option.value" class="ss-reset-button gi-role-option" :class="{ 'gi-role-option-active': role === option.value, 'gi-role-option-locked': minor }" @tap="pickRole(option.value)">
              <view class="gi-role-copy"><text class="gi-role-name">{{ option.label }}</text><text class="gi-role-hint">{{ option.hint }}</text></view>
              <view class="gi-role-radio" :class="{ 'gi-role-radio-on': role === option.value }" />
            </button>
          </view>
        </uni-card></view>

        <view class="gi-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="20px">
          <view class="gi-minor-row" @tap="toggleMinor">
            <view class="gi-minor-copy"><text class="gi-minor-title">TA 是未成年孙辈</text><text class="gi-minor-note">未成年加入需监护人同意，且默认只能「仅收通知」</text></view>
            <switch :checked="minor" color="#246A54" style="transform:scale(.8);" @tap.stop />
          </view>
        </uni-card></view>

        <view class="gi-actions">
          <button class="ss-reset-button gi-primary" @tap="createInviteCard"><uni-icons type="paperplane" :size="20" color="#FFFFFF" /><text class="gi-primary-label">生成邀请卡</text></button>
        </view>
        <text class="gi-footer-note">邀请口令仅展示一次、24 小时内有效；受邀角色不能是家庭负责人。</text>
      </template>

      <template v-else>
        <view class="gi-panel gi-invite-card"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="24px 20px">
          <view class="gi-invite-head"><view class="gi-invite-icon"><uni-icons type="mail" :size="24" color="#246A54" /></view><text class="gi-invite-title">李家 · 邀请卡</text></view>
          <view class="gi-invite-token-row"><text class="gi-invite-token">{{ invite.token }}</text></view>
          <view class="gi-invite-meta"><text>角色：{{ roleLabels[invite.role] + (invite.minor ? '（未成年 · 已锁定仅收通知）' : '') }}</text><text>有效期：24 小时内（仅展示这一次）</text></view>
          <view v-if="invite.minor" class="gi-invite-minor-note"><uni-icons type="info" :size="13" color="#8C704D" /><text>需监护人同意后加入</text></view>
        </uni-card></view>
        <view class="gi-actions">
          <button class="ss-reset-button gi-primary" open-type="share" @tap="notice('演示','微信分享卡片样式以真实分享为准，本页仅演示邀请流程。')"><uni-icons type="weixin" :size="20" color="#FFFFFF" /><text class="gi-primary-label">微信发送给家人</text></button>
          <button class="ss-reset-button gi-secondary" @tap="reset"><text class="gi-secondary-label">再生成一张</text></button>
        </view>
      </template>
    </view></view>
  </s-layout>
</template>
<script>
  import { guardNotice } from '@/sheep/guard/demo';
  import { roleLabels, createInvite } from '@/sheep/guard/household';
  export default {
    data() {
      return {
        role: 'VIEWER',
        minor: false,
        invite: null,
        roleOptions: [
          { value: 'VIEWER', label: '可看数据', hint: '查看分享范围内的守护数据' },
          { value: 'NOTIFY_ONLY', label: '仅收通知', hint: '只接收紧急与关注通知' },
          { value: 'ADMIN', label: '管理员', hint: '可管理成员、设备与提醒' },
        ],
      };
    },
    computed: { roleLabels() { return roleLabels; }, },
    methods: {
      notice: guardNotice,
      toggleMinor() { this.minor = !this.minor; },
      pickRole(value) { if (!this.minor) this.role = value; },
      createInviteCard() { this.invite = createInvite({ role: this.role, minor: this.minor, relation: '家人' }); },
      reset() { this.invite = null; },
    },
  };
</script>
<style lang="scss">
  @import "@/sheep/guard/styles/page.scss";
  .demo-banner{display:flex;align-items:center;gap:7px;background:#FAF3E7;border:1rpx solid #E8D9BC;border-radius:12px;padding:9px 13px;margin-bottom:12px;}
  .demo-banner text{color:#8C704D;font-size:12px;line-height:18px;}
  .gi-panel{background:#FFFFFF;border:1rpx solid #E3E9E0;border-radius:20px;overflow:hidden;box-shadow:0 3px 14px rgba(35,59,50,.02);margin-bottom:14px;}
  .gi-card-title{display:block;font-size:16px;font-weight:600;color:#233B32;line-height:24px;}
  .gi-card-note{display:block;font-size:12px;color:#6D7D74;line-height:19px;margin-top:5px;margin-bottom:14px;}
  .gi-role-options{display:flex;flex-direction:column;gap:10px;}
  .gi-role-option{display:flex;align-items:center;justify-content:space-between;gap:12px;width:100%;text-align:left;border:1rpx solid #E3E9E0;border-radius:14px;padding:14px 15px;background:#FFFFFF;min-height:64px;}
  .gi-role-option-active{border-color:#246A54;background:#F4F8F3;}
  .gi-role-option-locked{opacity:.55;}
  .gi-role-copy{flex:1;min-width:0;}
  .gi-role-name{display:block;font-size:15px;font-weight:600;color:#233B32;line-height:22px;}
  .gi-role-hint{display:block;font-size:12px;color:#6D7D74;line-height:18px;margin-top:3px;}
  .gi-role-radio{width:20px;height:20px;border-radius:50%;border:2px solid #C7D3C8;flex-shrink:0;box-sizing:border-box;}
  .gi-role-radio-on{border-width:6px;border-color:#246A54;}
  .gi-minor-row{display:flex;align-items:center;justify-content:space-between;gap:12px;}
  .gi-minor-copy{flex:1;min-width:0;}
  .gi-minor-title{display:block;font-size:15px;font-weight:600;color:#233B32;line-height:22px;}
  .gi-minor-note{display:block;font-size:12px;color:#6D7D74;line-height:18px;margin-top:3px;}
  .gi-actions{margin-top:22px;}
  .gi-primary{display:flex;align-items:center;justify-content:center;width:100%;min-height:52px;padding:14px 18px;border-radius:14px;line-height:24px;background:#246A54;color:#FFFFFF;}
  .gi-primary-label{font-size:16px;line-height:24px;font-weight:500;margin-left:9px;white-space:nowrap;}
  .gi-secondary{display:flex;align-items:center;justify-content:center;width:100%;min-height:48px;margin-top:12px;padding:12px 16px;border:1rpx solid #D1DFD1;border-radius:14px;line-height:22px;background:#FFFFFF;color:#246A54;}
  .gi-secondary-label{font-size:15px;line-height:22px;}
  .gi-footer-note{display:block;color:#98A198;font-size:11px;line-height:19px;margin-top:16px;text-align:center;}
  .gi-invite-head{display:flex;align-items:center;gap:11px;}
  .gi-invite-icon{width:44px;height:44px;border-radius:14px;background:#EAF1E8;display:flex;align-items:center;justify-content:center;}
  .gi-invite-title{font-size:19px;font-weight:600;color:#233B32;}
  .gi-invite-token-row{margin-top:20px;background:#F4F8F3;border:1rpx dashed #9FBEAA;border-radius:14px;padding:18px;text-align:center;}
  .gi-invite-token{font-size:34px;letter-spacing:12px;font-weight:600;color:#246A54;}
  .gi-invite-meta{margin-top:14px;}
  .gi-invite-meta text{display:block;font-size:13px;color:#6D7D74;line-height:21px;}
  .gi-invite-minor-note{display:flex;align-items:center;gap:6px;margin-top:10px;background:#FAF3E7;border-radius:10px;padding:9px 11px;}
  .gi-invite-minor-note text{color:#8C704D;font-size:12px;line-height:18px;}
</style>
