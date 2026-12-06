import DeviceApi from '@/sheep/api/guard/device';
import {baseUrl} from '@/sheep/config';

// One shared socket for the guard home page: a single ticket carries all visible devices
// (server caps at 20). No supplier credentials or tokens in URL; the server closes the
// socket at 300s and this module reconnects with a fresh ticket. Data updates are shown
// through updatedAt, so onState carries connection changes only.
export function subscribeDevices(deviceIds,onData,onState){
 const wanted=new Set((deviceIds||[]).map(String));
 if(!wanted.size){onState('');return ()=>{};}
 let stopped=false,socket=null,retry=null,ping=null,attempt=0;
 const clear=()=>{clearTimeout(retry);clearInterval(ping)};
 const reconnect=()=>{clearInterval(ping);if(!stopped){onState('连接已断开，正在重连');retry=setTimeout(connect,Math.min(30000,2000*2**Math.min(attempt++,4)))}};
 async function connect(){
  if(stopped)return;onState('正在连接实时数据');
  try{
   const grant=await DeviceApi.tickets([...wanted]);if(stopped)return;
   const url=import.meta.env.SHOPRO_GUARD_WEBSOCKET_URL || String(baseUrl||'').replace(/\/$/,'').replace(/^http/,'ws')+grant.path;
   if(!/^wss?:\/\//.test(url))throw new Error('请配置实时服务地址');
   const task=uni.connectSocket({url,complete(){}});socket=task;
   task.onOpen(()=>{if(stopped){task.close({fail:()=>{}});return}task.send({data:JSON.stringify({type:'subscribe',ticket:grant.ticket})})});
   task.onMessage(event=>{
    if(stopped||socket!==task)return;
    try{const frame=JSON.parse(event.data);
     if(frame.type==='subscribed'){attempt=0;onState('实时连接已建立');ping=setInterval(()=>task.send({data:'{"type":"ping"}'}),20000)}
     if(frame.type==='device-data'&&wanted.has(String(frame.data?.deviceId)))onData(frame.data);
    }catch(error){onState('收到无法识别的数据')}
   });
   task.onClose(()=>{if(socket===task){socket=null;reconnect()}});
   task.onError(()=>{if(socket===task){socket=null;try{task.close({fail:()=>{}})}catch(error){}reconnect()}});
  }catch(error){onState(error?.message||'实时连接失败');if(!stopped)retry=setTimeout(connect,30000)}
 }
 connect();
 return ()=>{stopped=true;clear();if(socket){socket.close({fail:()=>{}});socket=null}};
}
