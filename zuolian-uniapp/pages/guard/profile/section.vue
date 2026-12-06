<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}" :title="title">
    <view class="guard-page"><view class="gp-content">
      <template v-if="kind==='family'">
        <view class="gp-intro"><text class="gp-intro-title">家人的守护档案</text><text class="gp-intro-description">按守护对象查看设备，授权由后台配置。</text></view>
        <view class="gp-panel gp-person-panel" v-for="(person, pi) in people" :key="person.key || person.name"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="20px">
          <view class="gp-person-heading"><view class="gp-avatar" :class="{'gp-avatar-warm': pi % 2 === 1}"><text>{{person.name.slice(0,1)}}</text></view><view class="gp-person-copy"><text class="gp-person-name">{{person.name}}</text><text class="gp-caption">{{person.devices.length}} 台绑定设备</text></view></view>
          <view class="gp-person-devices"><button class="ss-reset-button gp-device-row" v-for="d in person.devices" :key="d.id" @tap="go('device/detail', { id: d.id })"><uni-icons type="list" :size="13" color="#7A8980" /><text class="gp-device-name">{{d.name}}</text><text class="gp-device-state" :class="{'is-online': d.online}">{{d.stateText}}</text></button></view>
          <uni-list v-if="person.canManage" :border="false">
            <uni-list-item :title="person.hubDeviceId ? '修改主控设备ID' : '绑定主控设备ID'"
              :note="person.hubDeviceId ? '当前主控：' + person.hubDeviceId : '尚未绑定主控设备'"
              clickable show-arrow @click="openHubSettings(person)" />
          </uni-list>
          <button class="ss-reset-button gp-inline-action" @tap="notice('授权说明','设备与家人授权由后台管理。')"><text>查看授权说明</text><uni-icons type="right" :size="14" color="#6D7D74" /></button>
        </uni-card></view>
        <view class="gp-panel" v-if="loading"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="20px"><text class="gp-caption">正在加载守护数据…</text></uni-card></view>
        <view class="gp-panel" v-else-if="!people.length"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="24px 20px">
          <view class="gp-empty-icon"><uni-icons type="plusempty" :size="26" color="#7A8980" /></view>
          <text class="gp-empty-title">还没有绑定的守护设备</text>
          <text class="gp-empty-description">添加设备并为它选择守护角色后，这里会按守护对象展示。</text>
          <button class="ss-reset-button gp-primary" @tap="go('device/add')"><text>去添加设备</text></button>
        </uni-card></view>
        <view class="gp-footnote"><uni-icons type="info" :size="15" color="#8B9890" /><text class="gp-footnote-copy">主控可在这里调整，设备与家人授权仍由后台管理。</text></view>
      </template>
      <template v-else-if="kind==='plans'">
        <view class="gp-intro"><text class="gp-intro-title">了解家庭服务</text><text class="gp-intro-description">查看不同方案，找到适合家人的服务。</text></view>
        <view class="gp-panel gp-plan-panel" v-for="plan in plans" :key="plan.name"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="20px">
          <view class="gp-plan-heading"><view class="gp-menu-icon gp-plan-icon"><uni-icons :type="plan.icon" :size="24" color="#507660" /></view><view class="gp-plan-copy"><text class="gp-person-name">{{plan.name}}</text><text class="gp-plan-description">{{plan.note}}</text></view></view>
          <button class="ss-reset-button gp-inline-action" @tap="notice('订阅展示','套餐与支付暂未接入，不会创建订单或扣款。')"><text>了解服务</text><uni-icons type="right" :size="14" color="#6D7D74" /></button>
        </uni-card></view>
        <view class="gp-footnote"><uni-icons type="info" :size="15" color="#8B9890" /><text class="gp-footnote-copy">当前仅展示服务方案，不会创建订单或扣款。</text></view>
      </template>
      <template v-else-if="kind==='privacy'">
        <view class="gp-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="22px 20px"><view class="gp-privacy-icon"><uni-icons type="locked" :size="28" color="#507660" /></view><text class="gp-privacy-title">了解数据与分享范围</text><text class="gp-privacy-description">设备查看与个人报告的权限分别管理，让分享范围更清楚。</text></uni-card></view>
        <view class="gp-section-heading"><text>分享与授权</text></view>
        <view class="gp-panel"><uni-list :border="false"><uni-list-item v-for="scope in scopes" :key="scope.title" :clickable="true" :showArrow="true" @click="notice('授权设置展示','当前为页面演示，不会改变老人同意状态、设备授权或报告权限。')"><template #header><view class="gp-menu-icon"><uni-icons :type="scope.icon" :size="21" color="#507660" /></view></template><template #body><view class="gp-menu-copy"><text class="gp-menu-title">{{scope.title}}</text><text class="gp-menu-description">{{scope.note}}</text></view></template></uni-list-item></uni-list></view>
        <view class="gp-rule-note"><uni-icons type="info" :size="17" color="#6D7D74" /><text class="gp-rule-copy">共享设备不会自动共享个人快检报告；页面演示不会改变真实授权。</text></view>
      </template>
      <template v-else>
        <view class="gp-intro"><text class="gp-intro-title">把关心留给家人</text><text class="gp-intro-description">听一句叮嘱，也给家人留句话。</text></view>
        <view class="gp-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="20px">
          <view class="gp-letter-author"><view class="gp-avatar gp-avatar-small gp-avatar-warm"><text>妈</text></view><view><text class="gp-menu-title">妈妈的回复</text><text class="gp-caption">语音家书</text></view></view>
          <text class="gp-letter-quote">“中午记得好好吃饭。”</text>
          <button class="ss-reset-button gp-play" @tap="notice('语音回复','当前没有可播放的真实语音文件。')"><uni-icons type="sound" :size="20" color="#47765C" /><text class="gp-play-label">听回复</text></button>
        </uni-card></view>
        <view class="gp-section-heading"><text>写给家人</text></view>
        <view class="gp-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="18px">
          <uni-easyinput type="textarea" v-model="draft" :maxlength="500" :inputBorder="false" placeholder="今天过得怎么样？写下想对家人说的话…" :styles="{color:'#233B32',backgroundColor:'#F6F8F4'}" primaryColor="#246A54" />
          <view class="gp-input-counter"><text>{{draft.length}} / 500</text></view>
          <button class="ss-reset-button gp-primary" @tap="notice('暂未接入发送','文字只保留在本页，不会上传、发送或写入业务数据库。')"><uni-icons type="paperplane" :size="20" color="#FFFFFF" /><text class="gp-primary-label">发送家书</text></button>
        </uni-card></view>
        <view class="gp-footnote"><uni-icons type="info" :size="15" color="#8B9890" /><text class="gp-footnote-copy">当前为页面演示，文字不会实际发送。</text></view>
      </template>
    </view></view>
    <s-guard-hub-binding :show="hubSheetVisible" :subject="hubSubject"
      @close="hubSheetVisible = false" @bound="onHubBound" />
  </s-layout>
</template>
<script>
  import { demoDevices, goGuard, guardNotice } from '@/sheep/guard/demo';
  import { deviceApiEnabled, loadDevices, DeviceApi } from '@/sheep/guard/devices';
  import { buildGuardPeople } from '@/sheep/guard/subjects';
  import { markDemoMessageRead } from '@/sheep/guard/messages';
  import $store from '@/sheep/store';
  // 2026-11-06 the family archive groups the login member's real bound devices by subject;
  // demo fixtures stay only behind the design preview switch, and failures never fall back.
  export default {
    data() { return {
      kind:'family',draft:'',people:[],loading:false,visible:false,peopleLoadVersion:0,hubSheetVisible:false,hubSubject:null,
      scopes:[{title:'设备数据分享',note:'了解守护对象与设备查看权限',icon:'staff'},{title:'个人报告可见范围',note:'个人报告不随设备自动共享',icon:'locked'},{title:'数据使用说明',note:'了解设备数据与报告的使用范围',icon:'info'}],
      plans:[{name:'免费体验',note:'了解基础服务',icon:'gift'},{name:'故事册',note:'记录一家人的故事',icon:'compose'},{name:'长相伴',note:'了解陪伴服务',icon:'heart'},{name:'全家福',note:'了解家庭服务方案',icon:'staff'}],
    }; },
    onLoad(q) { this.kind=['family','plans','privacy','letters'].includes(q.kind)?q.kind:'family';if(this.kind==='letters')markDemoMessageRead('letter'); },
    onShow() { this.visible = true; this.refreshPeople(); },
    onHide() { this.visible = false; this.peopleLoadVersion++; this.loading = false; this.hubSheetVisible = false; },
    onUnload() { this.visible = false; this.peopleLoadVersion++; this.hubSheetVisible = false; },
    computed: {
      title() { return {family:'守护对象与家人',plans:'订阅与服务',privacy:'隐私与授权',letters:'语音家书'}[this.kind]; },
    },
    methods: {
      notice: guardNotice, go: goGuard,
      openHubSettings(person) {
        if (!deviceApiEnabled || !person.canManage || !$store('user').isLogin) return;
        this.hubSubject = { id: person.key, name: person.name, hubDeviceId: person.hubDeviceId };
        this.hubSheetVisible = true;
      },
      onHubBound(result) {
        if (!$store('user').isLogin) return;
        this.people = this.people.map(person => person.key === String(result.subjectId)
          ? { ...person, hubDeviceId: result.hubDeviceId } : person);
        this.refreshPeople();
      },
      async refreshPeople() {
        if(this.kind!=='family') return;
        if(!deviceApiEnabled) {
          this.people=['爸爸','妈妈'].map(name=>({name,devices:demoDevices.filter(d=>d.subject===name).map(d=>({...d,stateText:d.online?'在线':'离线'}))}));
          return;
        }
        if(!$store('user').isLogin) { this.people=[]; return; }
        if(this.loading) return;
        const version=++this.peopleLoadVersion;
        this.loading=true;
        try {
          const [devices,response]=await Promise.all([loadDevices(),DeviceApi.mySubjectList()]);
          if(!this.visible || version!==this.peopleLoadVersion || !$store('user').isLogin) return;
          this.people=buildGuardPeople(devices,response?.list || []);
        } catch(error) {
          if(!this.visible || version!==this.peopleLoadVersion) return;
          uni.showToast({ title: error.message || '守护数据加载失败', icon: 'none' });
          this.people=[];
        } finally { if(version===this.peopleLoadVersion) this.loading=false; }
      },
    },
  };
</script>
<style lang="scss">
  @import "@/sheep/guard/styles/page.scss";
  @import "@/sheep/guard/styles/profile.scss";
  .gp-device-row{display:flex;align-items:center;gap:6px;height:38px;padding:0 12px;border:1rpx solid #E3E9E0;border-radius:11px;background:#FFFFFF;margin-bottom:8px;}
  .gp-device-row:last-child{margin-bottom:0;}
  .gp-device-name{flex:1;min-width:0;font-size:13px;color:#304B3B;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;text-align:left;}
  .gp-device-state{font-size:11px;color:#8B9890;}
  .gp-device-state.is-online{color:#246A54;}
  .gp-empty-icon{display:flex;align-items:center;justify-content:center;width:44px;height:44px;border-radius:14px;background:#F1F5EB;margin:0 auto 14px;}
  .gp-empty-title{display:block;text-align:center;font-size:16px;font-weight:600;color:#233B32;}
  .gp-empty-description{display:block;text-align:center;font-size:12px;color:#7A8980;margin:7px 0 16px;}
</style>
