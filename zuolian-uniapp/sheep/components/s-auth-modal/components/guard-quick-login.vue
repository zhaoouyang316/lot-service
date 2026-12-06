<template><view class="guard-quick-login">
 <template v-if="policyKind">
  <text class="gql-title">{{policyDocument.title}}</text>
  <scroll-view scroll-y class="gql-policy-content"><view v-for="section in policyDocument.sections" :key="section[0]" class="gql-policy-section"><text class="gql-policy-heading">{{section[0]}}</text><text class="gql-policy-copy">{{section[1]}}</text></view><s-guard-legal-contact /></scroll-view>
  <button class="ss-reset-button gql-button" @tap="policyKind=''">返回登录</button>
  <button class="ss-reset-button gql-cancel" hover-class="gql-cancel-pressed" @tap="cancelLogin">取消</button>
 </template>
 <template v-else>
 <view class="gql-symbol"><uni-icons type="locked" :size="27" color="#246A54" /></view>
 <text class="gql-title">登录小享守护</text><text class="gql-subtitle">把关心，放在身边</text>
 <!-- #ifdef MP-WEIXIN -->
 <button class="ss-reset-button gql-button" :open-type="agreed?'getPhoneNumber':''" @tap="checkAgreement" :disabled="busy" :loading="busy" @getphonenumber="quickLogin">{{busy?'正在登录':'手机号快捷登录'}}</button>
 <!-- #endif -->
 <!-- #ifndef MP-WEIXIN -->
 <button class="ss-reset-button gql-button" @tap="miniProgramOnly">手机号快捷登录</button>
 <!-- #endif -->
 <text class="gql-hint">授权手机号后即可登录</text><text v-if="error" class="gql-error">{{error}}</text>
 <view class="gql-agreement"><checkbox-group @change="changeAgreement"><label class="gql-check"><checkbox value="agree" :checked="agreed" color="#246A54" /><text>我已阅读并同意</text></label></checkbox-group><text class="gql-link" @tap.stop="openPolicy('terms')">《用户协议》</text><text>和</text><text class="gql-link" @tap.stop="openPolicy('privacy')">《隐私政策》</text></view>
 <button class="ss-reset-button gql-cancel" hover-class="gql-cancel-pressed" @tap="cancelLogin">取消</button>
</template></view></template>
<script>
import sheep from '@/sheep';
import {guardLegalDocuments} from '@/sheep/guard/legal';
export default {emits:['success','cancel'],
 data(){return {busy:false,error:'',agreed:false,policyKind:'',dismissed:false}},
 beforeUnmount(){this.dismissed=true;},
 computed:{policyDocument(){return guardLegalDocuments[this.policyKind]||guardLegalDocuments.terms}},
 methods:{
  changeAgreement(e){this.agreed=(e.detail.value||[]).includes('agree')},
  checkAgreement(){if(!this.agreed){this.error='请先阅读并同意用户协议和隐私政策';return false}this.error='';return true},
  openPolicy(kind){this.policyKind=kind==='privacy'?'privacy':'terms'},
  cancelLogin(){this.dismissed=true;this.$emit('cancel');},
  miniProgramOnly(){if(!this.checkAgreement())return;uni.showToast({title:'请在小享守护小程序中使用此功能',icon:'none'})},
  async quickLogin(event){
   if(this.dismissed||this.busy||!this.checkAgreement())return;
   if(event.detail?.errMsg!=='getPhoneNumber:ok'||!event.detail?.code){this.cancelLogin();return;}
   this.busy=true;this.error='';
   try{
    const success=await sheep.$platform.useProvider().mobileLogin(event.detail);
    if(this.dismissed)return;
    if(!success){this.error='登录未完成，请稍后重试';return;}
    try{await sheep.$store('user').getInfo()}catch(error){/* Profile offers identity retry. */}
    if(!this.dismissed)this.$emit('success');
   }catch(error){this.error='登录暂不可用，请稍后重试'}finally{this.busy=false}
  },
 },
};
</script>
<style scoped lang="scss">
.guard-quick-login{padding:4px 0 calc(12px + env(safe-area-inset-bottom));text-align:center;}
.gql-symbol{width:60px;height:60px;background:#E6EFE1;border-radius:19px;display:flex;align-items:center;justify-content:center;margin:0 auto 18px;}
.gql-title{display:block;font-size:23px;font-weight:600;color:#233B32;}.gql-subtitle{display:block;margin-top:8px;color:#7A8980;font-size:14px;}
.gql-button{width:100%;height:50px;line-height:50px;border-radius:13px;background:#246A54;color:white;font-size:16px;margin-top:30px;}.gql-button[disabled]{background:#8DAF9D;color:white;}
.guard-quick-login .gql-cancel {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 136px;
  min-height: 46px;
  margin: 10px auto 0;
  padding: 0 16px;
  border: 0;
  border-radius: 23px;
  background: #F0F4F0;
  color: #36584A;
  font-size: 15px;
  font-weight: 500;
  line-height: 1.4;
}
.guard-quick-login .gql-cancel::after { border: 0; }
.guard-quick-login .gql-cancel-pressed { background: #E0EBE3; }
.gql-hint{display:block;font-size:12px;color:#8B9890;margin-top:14px;}.gql-error{display:block;font-size:13px;line-height:21px;color:#996B48;margin-top:12px;}
.gql-agreement{display:flex;align-items:center;justify-content:center;flex-wrap:wrap;font-size:12px;line-height:24px;color:#8B9890;margin-top:18px;}.gql-check{display:flex;align-items:center;min-height:36px;}.gql-check checkbox{transform:scale(.75);margin-left:-6px;margin-right:-2px;}.gql-link{color:#246A54;min-height:36px;display:flex;align-items:center;}
.gql-policy-content{height:50vh;text-align:left;margin-top:20px;}.gql-policy-section{margin-top:20px;}.gql-policy-heading{display:block;color:#233B32;font-size:15px;font-weight:600;line-height:24px;}.gql-policy-copy{display:block;margin-top:8px;color:#586D60;font-size:13px;line-height:24px;}
</style>
