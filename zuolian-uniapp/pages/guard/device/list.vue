<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}" title="我的设备" :guardShowMenu="false" :guardShowBack="false">
    <view class="guard-page"><view class="g-content">
      <view class="guard-device-tools">
        <view v-if="!guestMode" class="device-list-actions">
          <uni-tag :text="'共 '+totalCount+' 台设备'" customStyle="background:#EDF2E9;color:#6D7D74;border:none;border-radius:8px;padding:7px 9px;font-size:12px;line-height:18px;" />
          <view class="device-list-online"><view class="device-list-online-dot" /><text>{{onlineCount}} 台在线</text></view>
        </view>
        <view class="guard-role-filters"><su-tabs backgroundColor="#F6F7F3" :border="false" :list="filterTabs" :current="filters.indexOf(filter)" :scrollable="filters.length>4" :lineWidth="0" :lineHeight="0" :activeStyle="{color:'#246A54',fontWeight:'600',backgroundColor:'#E6EFE1',border:'1px solid #CDDDC8',borderRadius:'11px',boxSizing:'border-box',width:'100%',textAlign:'center',padding:'8px 0',lineHeight:'22px',fontSize:'14px'}" :inactiveStyle="{color:'#7A8980',fontWeight:'400',backgroundColor:'#FFFFFF',border:'1px solid #E3E9E0',borderRadius:'11px',boxSizing:'border-box',width:'100%',textAlign:'center',padding:'8px 0',lineHeight:'22px',fontSize:'14px'}" :itemStyle="filters.length>4?{height:'48px',padding:'0 4px',width:'88px'}:{height:'48px',padding:'0 4px'}" @change="changeFilter" /></view>
      </view>
      <view class="device-results" :key="filter">
      <view v-if="guestMode" class="g-empty">添加设备后可在这里查看设备状态</view>
      <view v-else-if="loading" class="g-empty">正在读取设备…</view>
      <view v-else-if="error" class="g-empty"><text>{{error}}</text><button class="ss-reset-button g-secondary" @tap="load">重新加载</button></view>
      <template v-else>
      <view v-if="filter!=='全部'" class="device-list-result"><text>{{filterLabel}}的设备 · {{filtered.length}} 台</text></view>
      <s-guard-device-card v-for="d in filtered" :key="d.id" :device="d" @select="go('device/detail',{id:d.id})" />
      <view v-if="!filtered.length" class="g-empty">没有符合条件的设备</view>
      </template>
      </view>
      <!-- 2026-11-24 品类模板预览入口（P-20~23 demo，纯跳转，不影响上方真实列表） -->
      <button class="ss-reset-button device-template-link" @tap="openTemplates"><uni-icons type="list" :size="14" color="#6D7D74" /><text>品类详情模板预览（P-20~23 演示）</text><uni-icons type="right" :size="13" color="#9FAAB3" /></button>
    </view><s-guard-tabbar active="设备" /></view>
  </s-layout>
</template>
<script>
  import { demoDevices, goGuard } from '@/sheep/guard/demo';
  import { deviceApiEnabled, loadDevices } from '@/sheep/guard/devices';
  import $store from '@/sheep/store';
  export default {
    data(){return {filter:'全部',devices:deviceApiEnabled?[]:demoDevices,loading:false,error:''};},
    onShow(){if(deviceApiEnabled)this.load();},
    computed:{
      guestMode(){return deviceApiEnabled && !$store('user').isLogin;},
      totalCount(){return this.devices.length;},
      onlineCount(){return this.devices.filter(d=>d.online).length;},
      filters(){return ['全部',...new Set(this.devices.map(d=>deviceApiEnabled?d.subjectId:d.subject).filter(name=>name&&name!=='未分配'))];},
      filterTabs(){return this.filters.map(name=>({name:name==='全部'?'全部设备':deviceApiEnabled?(this.devices.find(d=>d.subjectId===name)?.subject||'守护对象'):name}));},
      filterLabel(){return this.filterTabs[this.filters.indexOf(this.filter)]?.name||'当前对象';},
      filtered(){return this.devices.filter(d=>this.filter==='全部'||(deviceApiEnabled?d.subjectId:d.subject)===this.filter);},
    },
    methods:{
      go:goGuard,
      // P-20~23 品类模板预览（demo 原型入口，纯跳转）
      openTemplates(){
        uni.showActionSheet({
          itemList:['睡眠监测（睡测仪）','浴室安全（毫米波）','坐垫监测（评估垫）','通用三方（状态级）'],
          success:({tapIndex})=>{
            const routes=['device/template-sleep','device/template-bath','device/template-pad','device/template-third'];
            if(routes[tapIndex])goGuard(routes[tapIndex]);
          },
        });
      },
      async load(){
        if(this.guestMode || this.loading)return;
        this.loading=true;this.error='';this.devices=[];
        try{this.devices=await loadDevices();if(!this.filters.includes(this.filter))this.filter='全部';}
        catch(error){this.error=error?.message||'设备读取失败，请检查登录或授权';}
        finally{this.loading=false;}
      },
      changeFilter(e){
        const index=Number(e.index);
        const next=Number.isInteger(index)?this.filters[index]:null;
        if(!next||next===this.filter)return;
        this.filter=next;
        this.$nextTick(()=>{
          if(this.filter!==next)return;
          uni.pageScrollTo({scrollTop:0,duration:0,fail:()=>{}});
        });
      },
    },
  };
</script>
<style lang="scss">
  @import "@/sheep/guard/styles/page.scss";
  .guard-device-tools{position:sticky;top:var(--guard-header-height,48px);z-index:30;background:#F6F7F3;padding-top:4px;padding-bottom:8px;margin-top:-4px;margin-bottom:12px;box-shadow:0 8px 10px -10px rgba(35,59,50,.15)}
  .device-list-actions{display:flex;align-items:center;justify-content:flex-start;min-height:32px;padding:0 0 4px;}
  .device-list-result{padding:0 3px 12px;color:#7A8980;font-size:12px;line-height:20px;}
  .device-list-online{display:flex;align-items:center;margin-left:12px;color:#507660;font-size:12px;line-height:22px;}
  .device-list-online-dot{width:5px;height:5px;border-radius:50%;background:#5C9777;margin-right:6px;}
  .guard-role-filters{margin:4px -4px 0;}
  .device-template-link{display:flex;align-items:center;justify-content:center;gap:6px;min-height:44px;margin-top:6px;color:#6D7D74;font-size:12px;border:1rpx dashed #D7DED5;border-radius:12px;background:#FBFCFB;}
  /* #ifdef H5 */
  .device-results{overflow-anchor:none;}
  /* #endif */
</style>
