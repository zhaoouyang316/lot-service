<template><s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" :title="document.title" :guardShowMenu="false" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}"><view class="legal-page"><uni-card :is-shadow="false" margin="0" padding="20px" spacing="0"><text class="legal-title">小享守护{{document.title}}</text><text class="legal-version">更新日期 {{ updatedAt }}</text><view v-for="section in document.sections" :key="section[0]" class="legal-section"><text class="legal-heading">{{section[0]}}</text><text class="legal-copy">{{section[1]}}</text></view><s-guard-legal-contact /></uni-card><button v-if="returnLogin" class="ss-reset-button legal-return" @tap="backToLogin">返回登录</button></view></s-layout></template>
<script>
import {guardLegalDocuments,guardLegalUpdatedAt} from '@/sheep/guard/legal';
export default {
 data(){return {kind:'terms',returnLogin:false}},
 computed:{
  document(){return guardLegalDocuments[this.kind]||guardLegalDocuments.terms},
  updatedAt(){return this.document.updatedAt||guardLegalUpdatedAt},
 },
 onLoad(q){this.kind=q.kind==='privacy'?'privacy':'terms';this.returnLogin=q.login==='1'},
 methods:{backToLogin(){uni.navigateBack({delta:1,fail:()=>uni.redirectTo({url:'/pages/guard/profile/index'})})}},
};
</script>
<style scoped lang="scss">.legal-page{padding:18px 16px 40px;background:#F6F7F3;}.legal-title{display:block;font-size:23px;font-weight:600;color:#233B32;}.legal-version{display:block;margin-top:10px;font-size:12px;color:#7A8980;}.legal-section{margin-top:24px;}.legal-heading{display:block;font-size:16px;font-weight:600;color:#233B32;line-height:25px;}.legal-copy{display:block;margin-top:9px;font-size:14px;color:#586D60;line-height:26px;}.legal-return{margin-top:20px;background:#246A54;color:white;border-radius:12px;font-size:16px;line-height:48px;}</style>
