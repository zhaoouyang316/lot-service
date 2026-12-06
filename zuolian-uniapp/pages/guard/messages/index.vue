<template>
  <s-layout :guardShowBack="false" :guardShowMenu="false" menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}" title="消息">
    <view class="guard-page"><view class="g-content">
      <view class="message-tools">
        <view class="message-search-row">
          <uni-search-bar v-model="search" placeholder="搜索消息内容" cancelButton="none" :radius="12" bgColor="#FFFFFF" style="flex:1;min-width:0;padding:0;" />
          <button v-if="unreadCount" class="ss-reset-button message-read-all" @tap="markAllRead"><text class="message-read-all-label">全部已读</text></button><text v-else class="message-list-count">暂无未读</text>
        </view>
        <su-tabs backgroundColor="#F6F7F3" :border="false" :list="categoryTabs" :current="categories.findIndex(c=>c.key===filter)" :scrollable="false" :lineWidth="18" :lineHeight="3" lineColor="#246A54" :activeStyle="{color:'#246A54',fontWeight:'600',fontSize:'16px'}" :inactiveStyle="{color:'#7A8980',fontWeight:'400',fontSize:'15px'}" :itemStyle="{height:'48px',padding:'0 12px'}" @change="changeCategory" />
      </view>
      <view v-if="renderedCategory">
        <view v-if="search.trim() && filtered.length" class="message-search-result">{{ filtered.length }} 条结果</view>
        <s-guard-message-card v-for="m in filtered" :key="renderedCategory + '-' + m.id" :message="m" :unread="isUnread(m)" @select="open" />
        <view v-if="!filtered.length" class="g-empty">{{emptyText}}</view>
        <text v-if="visibleDemoRows.length" class="g-note">求助与设备提醒为示例</text>
      </view>
    </view><s-guard-tabbar active="消息" /></view>
  </s-layout>
</template>
<script>
  import { goGuard } from '@/sheep/guard/demo';
  import { demoMessages, getDemoUnreadCount, isDemoMessageUnread, markAllDemoMessagesRead, filterDemoMessages } from '@/sheep/guard/messages';
  import { toFamilyConversationCard } from '@/sheep/guard/im-conversation';
  import ImApi from '@/sheep/api/im';
  import $store from '@/sheep/store';
  export default {
    data(){
      return {
        search:'', filter:'全部', renderedCategory:'全部', categoryRenderVersion:0,
        conversations:[], convLoading:false, convError:'', convVersion:0,
        categories:[{key:'全部',label:'全部'},{key:'求助',label:'求助'},{key:'设备',label:'设备'},{key:'家人',label:'家人'}],
      };
    },
    onShow(){this.loadConversations();},
    onUnload(){this.convVersion++;this.categoryRenderVersion++;},
    computed:{
      categoryTabs(){return this.categories.map(c=>({name:c.label}));},
      convCards(){return this.conversations.map(toFamilyConversationCard);},
      unreadCount(){return getDemoUnreadCount()+this.convCards.filter(c=>c.unreadCount>0).length;},
      visibleDemoRows(){
        const category=this.renderedCategory;
        if(!category||category==='家人') return [];
        return filterDemoMessages(demoMessages.filter(row=>row.type==='设备'||row.type==='求助'),category,this.search);
      },
      filtered(){
        if(this.renderedCategory==='家人') return this.matchConv(this.convCards);
        return this.renderedCategory==='全部'?[...this.matchConv(this.convCards),...this.visibleDemoRows]:this.visibleDemoRows;
      },
      emptyText(){
        if(this.convLoading&&(this.renderedCategory==='家人'||this.renderedCategory==='全部')) return '正在加载…';
        if(this.search.trim()) return '没有找到相关消息';
        if(this.renderedCategory==='家人') return this.convError||'暂无家人留言';
        return '暂无消息';
      },
    },
    methods:{
      changeCategory(e){
        const next=this.categories[Number(e?.index)]?.key;
        if(!next||next===this.filter) return;
        this.filter=next;
        if(!this.renderedCategory) return;
        const version=++this.categoryRenderVersion;
        // 微信端先通过 wx:if 移除旧列表，再等小程序视图更新完成后挂载新列表。
        this.renderedCategory='';
        this.$nextTick(()=>{
          if(version!==this.categoryRenderVersion) return;
          this.renderedCategory=this.filter;
          uni.pageScrollTo({scrollTop:0,duration:0,fail:()=>{}});
        });
      },
      matchConv(cards){
        const terms=String(this.search||'').trim().toLowerCase().split(/\s+/).filter(Boolean);
        if(!terms.length) return cards;
        return cards.filter(card=>terms.every(term=>(card.title+' '+card.description).toLowerCase().includes(term)));
      },
      isUnread(m){return m.peerId!=null?m.unreadCount>0:isDemoMessageUnread(m.id);},
      async markAllRead(){
        markAllDemoMessagesRead();
        const pending=this.convCards.filter(c=>c.unreadCount>0&&c.lastMessageId!=null);
        if(!pending.length) return;
        await Promise.all(pending.map(c=>ImApi.readMessages(c.peerId,c.lastMessageId).catch(()=>null)));
        this.loadConversations();
      },
      open(m){
        if(m.peerId!=null){goGuard('im/frame/index',{peerId:m.peerId,peerName:m.title});return;}
        // 2026-11-23 欠账四项 demo：求助/设备演示卡改跳事件处置原型页（旧 messages/detail 保留不动）。
        goGuard('messages/event',{id:m.id});
      },
      async loadConversations(){
        const version=++this.convVersion;
        if(!$store('user').isLogin){this.conversations=[];this.convLoading=false;this.convError='';return;}
        this.convLoading=true;this.convError='';
        try{
          const list=await ImApi.conversations();
          if(version===this.convVersion&&$store('user').isLogin) this.conversations=list||[];
        }catch(e){
          if(version!==this.convVersion) return;
          this.convError=e?.message||'留言加载失败';
          this.conversations=[];
        }finally{
          if(version===this.convVersion) this.convLoading=false;
        }
      },
    },
  };
</script>
<style lang="scss">
  @import "@/sheep/guard/styles/page.scss";
  .message-tools{position:sticky;top:var(--guard-header-height,48px);z-index:30;background:#F6F7F3;padding-top:4px;padding-bottom:8px;margin-top:-4px;margin-bottom:12px;box-shadow:0 8px 10px -10px rgba(35,59,50,.15);}
  .message-search-result{padding:0 2px 12px;color:#7A8980;font-size:12px;line-height:20px;}
  .message-search-row{display:flex;align-items:center;padding-bottom:4px;}
  .message-list-count{color:#98A198;font-size:11px;line-height:20px;margin-left:12px;white-space:nowrap;}
  .message-read-all{display:flex;align-items:center;justify-content:flex-end;min-width:60px;min-height:44px;padding:0 0 0 10px;line-height:22px;}
  .message-read-all-label{font-size:12px;color:#6D7D74;white-space:nowrap;}
</style>
