<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}" title="家庭建档">
    <view class="guard-page"><view class="g-content">
      <view class="demo-banner"><uni-icons type="info" :size="14" color="#8C704D" /><text>演示数据 · 不会提交真实业务</text></view>

      <template v-if="step === 'choice'">
        <view class="go-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="24px 20px">
          <view class="go-head"><view class="go-head-icon"><uni-icons type="home" :size="24" color="#246A54" /></view><view class="go-head-copy"><text class="go-head-title">欢迎使用小享守护</text><text class="go-head-caption">先建立一个家庭，再绑定守护设备</text></view></view>
          <view class="go-choices">
            <button class="ss-reset-button go-choice" @tap="step = 'create'"><view class="go-choice-icon"><uni-icons type="plus" :size="21" color="#246A54" /></view><view class="go-choice-copy"><text class="go-choice-title">创建新家庭</text><text class="go-choice-note">适合第一次使用，创建后你就是家庭负责人</text></view><uni-icons type="right" :size="15" color="#9FAAB3" /></button>
            <button class="ss-reset-button go-choice" @tap="step = 'join'"><view class="go-choice-icon"><uni-icons type="personadd" :size="21" color="#246A54" /></view><view class="go-choice-copy"><text class="go-choice-title">加入已有家庭</text><text class="go-choice-note">输入家人分享给你的邀请口令</text></view><uni-icons type="right" :size="15" color="#9FAAB3" /></button>
          </view>
        </uni-card></view>
        <text class="go-footer-note">中途退出不会丢失已填内容；加入家庭不需要老人确认，老人会收到一条知情通知。</text>
      </template>

      <template v-else-if="step === 'create'">
        <view class="go-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="20px">
          <text class="go-form-title">第 1 步 · 家庭信息</text>
          <view class="go-form-field"><text class="go-form-label">家庭名称</text><input class="go-form-input" v-model="familyName" placeholder="如：李家" placeholder-style="color:#9FAAB3;" /></view>
          <view class="go-form-field"><text class="go-form-label">你的称呼</text><input class="go-form-input" v-model="myRelation" placeholder="如：女儿" placeholder-style="color:#9FAAB3;" /></view>
          <view class="go-form-note"><uni-icons type="info" :size="13" color="#98A198" /><text>创建者默认为家庭负责人（管理员），可管理成员、设备与提醒</text></view>
        </uni-card></view>
        <view class="go-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="20px">
          <text class="go-form-title">第 2 步 · 首位守护对象</text>
          <view class="go-form-field"><text class="go-form-label">TA 的称呼</text><input class="go-form-input" v-model="elderName" placeholder="如：爸爸" placeholder-style="color:#9FAAB3;" /></view>
          <view class="go-form-note"><uni-icons type="info" :size="13" color="#98A198" /><text>设备交付后由后台完成绑定与授权；本人知情确认在中控屏进行</text></view>
        </uni-card></view>
        <view class="go-actions">
          <button class="ss-reset-button go-secondary" @tap="step = 'choice'"><text class="go-secondary-label">上一步</text></button>
          <button class="ss-reset-button go-primary" :disabled="!createReady" @tap="finishCreate"><text class="go-primary-label">完成建档</text></button>
        </view>
      </template>

      <template v-else-if="step === 'join'">
        <view class="go-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="20px">
          <text class="go-form-title">输入邀请口令</text>
          <view class="go-token-field"><input class="go-token-input" v-model="inviteToken" type="number" maxlength="6" placeholder="6 位数字口令" placeholder-style="color:#9FAAB3;" /></view>
          <text class="go-form-note-inline">口令 24 小时内有效；你将按邀请卡上注明的角色加入（默认「可看数据」）</text>
          <view class="go-form-note"><uni-icons type="info" :size="13" color="#98A198" /><text>成员上限 7 人（档位可配）；已是成员时重复加入不产生变化</text></view>
        </uni-card></view>
        <view class="go-actions">
          <button class="ss-reset-button go-secondary" @tap="step = 'choice'"><text class="go-secondary-label">上一步</text></button>
          <button class="ss-reset-button go-primary" :disabled="tokenReady ? false : true" @tap="finishJoin"><text class="go-primary-label">加入家庭</text></button>
        </view>
      </template>
    </view></view>
  </s-layout>
</template>
<script>
  import { goGuard } from '@/sheep/guard/demo';
  export default {
    data() {
      return { step: 'choice', familyName: '', myRelation: '', elderName: '', inviteToken: '' };
    },
    computed: {
      createReady() { return this.familyName.trim() && this.myRelation.trim() && this.elderName.trim(); },
      tokenReady() { return /^\d{6}$/.test(this.inviteToken); },
    },
    methods: {
      finishCreate() {
        uni.showModal({
          title: '建档完成（演示）',
          content: '家庭「' + this.familyName + '」与守护对象「' + this.elderName + '」已建立。真实环境将写入家庭表并为全体成员建立设备授权。',
          showCancel: false, confirmText: '查看家庭',
          success: () => goGuard('family/index'),
        });
      },
      finishJoin() {
        uni.showModal({
          title: '加入成功（演示）',
          content: '口令 ' + this.inviteToken + ' 校验通过，你已以「可看数据」身份加入家庭。',
          showCancel: false, confirmText: '查看家庭',
          success: () => goGuard('family/index'),
        });
      },
    },
  };
</script>
<style lang="scss">
  @import "@/sheep/guard/styles/page.scss";
  .demo-banner{display:flex;align-items:center;gap:7px;background:#FAF3E7;border:1rpx solid #E8D9BC;border-radius:12px;padding:9px 13px;margin-bottom:12px;}
  .demo-banner text{color:#8C704D;font-size:12px;line-height:18px;}
  .go-panel{background:#FFFFFF;border:1rpx solid #E3E9E0;border-radius:20px;overflow:hidden;box-shadow:0 3px 14px rgba(35,59,50,.02);margin-bottom:14px;}
  .go-head{display:flex;align-items:center;gap:13px;margin-bottom:18px;}
  .go-head-icon{width:46px;height:46px;border-radius:14px;background:#EAF1E8;display:flex;align-items:center;justify-content:center;flex-shrink:0;}
  .go-head-copy{flex:1;min-width:0;}
  .go-head-title{display:block;font-size:20px;font-weight:600;color:#233B32;line-height:28px;}
  .go-head-caption{display:block;font-size:13px;color:#6D7D74;margin-top:3px;}
  .go-choices{display:flex;flex-direction:column;gap:10px;}
  .go-choice{display:flex;align-items:center;gap:12px;width:100%;text-align:left;border:1rpx solid #E3E9E0;border-radius:14px;padding:15px;min-height:70px;background:#FFFFFF;}
  .go-choice-icon{width:42px;height:42px;border-radius:13px;background:#F1F5EF;display:flex;align-items:center;justify-content:center;flex-shrink:0;}
  .go-choice-copy{flex:1;min-width:0;}
  .go-choice-title{display:block;font-size:16px;font-weight:600;color:#233B32;line-height:23px;}
  .go-choice-note{display:block;font-size:12px;color:#6D7D74;line-height:18px;margin-top:3px;}
  .go-form-title{display:block;font-size:15px;font-weight:600;color:#233B32;line-height:22px;margin-bottom:14px;}
  .go-form-field{margin-bottom:14px;}
  .go-form-label{display:block;font-size:13px;color:#6D7D74;line-height:20px;margin-bottom:7px;}
  .go-form-input{width:100%;min-height:46px;background:#F1F5EF;border-radius:12px;padding:12px 14px;font-size:15px;color:#233B32;line-height:22px;box-sizing:border-box;}
  .go-form-note{display:flex;align-items:flex-start;gap:6px;margin-top:4px;}
  .go-form-note text{color:#98A198;font-size:11px;line-height:17px;}
  .go-form-note-inline{display:block;color:#98A198;font-size:12px;line-height:19px;margin-top:9px;}
  .go-token-field{background:#F4F8F3;border:1rpx dashed #9FBEAA;border-radius:14px;padding:14px;}
  .go-token-input{width:100%;text-align:center;font-size:26px;letter-spacing:14px;font-weight:600;color:#246A54;height:40px;line-height:40px;}
  .go-actions{display:flex;gap:10px;margin-top:20px;}
  .go-primary{flex:1;display:flex;align-items:center;justify-content:center;min-height:52px;padding:14px 18px;border-radius:14px;line-height:24px;background:#246A54;color:#FFFFFF;}
  .go-primary[disabled]{background:#E4E8E4;}
  .go-primary-label{font-size:16px;line-height:24px;font-weight:500;}
  .go-secondary{display:flex;align-items:center;justify-content:center;min-width:96px;min-height:52px;padding:12px 16px;border:1rpx solid #D1DFD1;border-radius:14px;line-height:22px;background:#FFFFFF;color:#246A54;}
  .go-secondary-label{font-size:15px;line-height:22px;}
  .go-footer-note{display:block;color:#98A198;font-size:11px;line-height:19px;margin-top:16px;text-align:center;}
</style>
