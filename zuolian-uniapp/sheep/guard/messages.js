// Demo-only read state. Replace with account-scoped server state before real integration.
import { reactive } from 'vue';
export const demoMessages=[
  {id:'sos',title:'爸爸发起了求助',time:'09:36',description:'求助胸卡 · 暂无家人确认',content:'爸爸按下了求助键，请及时了解情况并与家人联系。',type:'求助'},
  {id:'heart',title:'爸爸的心率记录提醒',time:'09:31',description:'智能睡测仪 · 设备上报超出设定范围',content:'设备上报的心率记录超出设定范围，可前往设备详情查看相关数据。',type:'设备'},
  {id:'letter',title:'妈妈回复了家书',time:'08:30',description:'看看家人今天说了什么',content:'中午记得好好吃饭。',type:'服务'},
];
const storageKey='guard-demo-message-read-v1';
const ids=demoMessages.map(m=>m.id);
function loadReadIds(){try{const saved=uni.getStorageSync(storageKey);return Array.isArray(saved)?ids.filter(id=>saved.includes(id)):[];}catch{return [];}}
export const demoMessageState=reactive({readIds:loadReadIds()});
export function isDemoMessageUnread(id){return ids.includes(id)&&!demoMessageState.readIds.includes(id);}
export function getDemoUnreadCount(){return demoMessages.filter(m=>m.id!=='letter'&&isDemoMessageUnread(m.id)).length;}
function save(){try{uni.setStorageSync(storageKey,[...demoMessageState.readIds]);}catch{/* Demo state stays in memory if storage is unavailable. */}}
export function markDemoMessageRead(id){if(isDemoMessageUnread(id)){demoMessageState.readIds=[...demoMessageState.readIds,id];save();}}
export function markAllDemoMessagesRead(){demoMessageState.readIds=[...ids];save();}

// Keyword matching for local design fixtures only; a real message API must search authorized content.
export function filterDemoMessages(messages,category='全部',query=''){
  const terms=String(query||'').trim().toLowerCase().split(/\s+/).filter(Boolean);
  return messages.filter(message=>{
    if(category!=='全部'&&message.type!==category)return false;
    const text=[message.title,message.description,message.content].map(value=>String(value||'')).join(' ').toLowerCase();
    return terms.every(term=>text.includes(term));
  });
}
