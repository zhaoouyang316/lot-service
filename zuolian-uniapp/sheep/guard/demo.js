// Local design fixtures only. Never use as a fallback for a failed device request.
export const demoDevices = [
 {id:'sample-bed',name:'智能睡测仪',subject:'爸爸',vendor:'中物云',source:'三方',topology:'云端设备',connection:'云端接入',icon:'bed',online:true,room:'卧室',quick:true,heart:68,breath:15,movement:0,updated:'09:41',gatewayId:null},
 {id:'sample-sos',name:'求助胸卡',subject:'爸爸',vendor:'座联',source:'自研',topology:'直连设备',connection:'MQTT',icon:'sos',online:true,room:'随身',quick:false,heart:null,breath:null,movement:null,updated:'09:36',gatewayId:null},
 {id:'sample-pad',name:'健康评估垫',subject:'妈妈',vendor:'中物云',source:'三方',topology:'云端设备',connection:'云端接入',icon:'pad',online:true,room:'客厅',quick:true,heart:72,breath:17,movement:0,updated:'09:28',gatewayId:null},
 {id:'sample-child',name:'床边感应器',subject:'妈妈',vendor:'座联',source:'自研',topology:'网关子设备',connection:'网关接入',icon:'device',online:false,room:'卧室',quick:false,heart:null,breath:null,movement:null,updated:'昨天 22:10',gatewayId:'sample-gateway'},
 {id:'sample-gateway',name:'家庭网关',subject:'未分配',vendor:'座联',source:'自研',topology:'网关',connection:'Wi-Fi',icon:'device',online:true,room:'客厅',quick:false,heart:null,breath:null,movement:null,updated:'09:42',gatewayId:null}
];
export function findDevice(id) { return demoDevices.find(item=>item.id===id) || null; }
export function goGuard(path, query={}) { const q=Object.keys(query).map(k=>encodeURIComponent(k)+'='+encodeURIComponent(query[k])).join('&'); uni.navigateTo({url:'/pages/guard/'+path+(q?'?'+q:'')}); }
export function guardNotice(title, content='本页仅演示，暂未接入业务接口。') { uni.showModal({title,content,showCancel:false,confirmText:'知道了'}); }
