<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}" title="设备详情 · 通用三方">
    <view class="guard-page"><view class="g-content">
      <view class="demo-banner"><uni-icons type="info" :size="14" color="#8C704D" /><text>演示数据 · 品类模板预览（P-23），不会提交真实业务</text></view>

      <view class="gt-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="20px">
        <view class="gt-head">
          <view class="gt-head-icon"><image src="/static/guard/icons/device.png" mode="aspectFit" class="gt-head-img" /></view>
          <view class="gt-head-copy"><view class="gt-name-row"><text class="gt-name">床边感应器</text><view class="gt-cat-tag"><text>通用三方</text></view></view><text class="gt-caption">妈妈 · 卧室 · 中物云 · 网关子设备</text></view>
          <view class="gt-status gt-status-off"><view class="gt-status-dot gt-status-dot-off" /><text>离线</text></view>
        </view>
        <view class="gt-tags">
          <view class="gt-tag"><text>三方接入</text></view>
          <view class="gt-tag"><text>云端设备</text></view>
          <view class="gt-tag"><text>所属网关：家庭网关</text></view>
        </view>
      </uni-card></view>

      <view class="gt-offline-note">
        <uni-icons type="info" :size="14" color="#8C704D" /><text>设备自昨天 22:10 起离线（约 11 小时）。离线期间不推断「安全」；以下为最后一次上报数据，请核对时间。</text>
      </view>

      <view class="gt-section-heading"><text>最新上报（状态级）</text><text class="gt-heading-note">昨天 22:10 · 每 5 分钟一帧</text></view>
      <view class="gt-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="18px">
        <view class="gt-kv" v-for="field in fields" :key="field.key">
          <text class="gt-kv-key">{{ field.key }}</text>
          <text class="gt-kv-value" :class="{ 'gt-kv-missing': field.value === null }">{{ field.value === null ? '—（未上报）' : field.value }}</text>
        </view>
        <view class="gt-kv-note"><uni-icons type="info" :size="13" color="#98A198" /><text>家属端只展示分类后的状态字段，不透出原始报文；未上报字段如实显示缺失，不显示旧值。</text></view>
      </uni-card></view>

      <view class="gt-section-heading"><text>数据来源</text></view>
      <view class="gt-panel gt-list-panel"><uni-list :border="false">
        <uni-list-item title="供应商" rightText="中物云（三方）" />
        <uni-list-item title="接入方式" rightText="MQTT 云端上报" />
        <uni-list-item title="上报频率" rightText="每 5 分钟" />
        <uni-list-item title="最近上报" rightText="昨天 22:10" />
      </uni-list></view>

      <view class="gt-section-heading"><text>常用操作</text></view>
      <view class="gt-panel gt-list-panel"><uni-list :border="false">
        <uni-list-item title="检测记录" note="三方历史聚合查询" :clickable="true" :showArrow="true" @click="go('device/history', { id: 'sample-child' })" />
        <uni-list-item title="所属网关" note="查看主控网关状态" :clickable="true" :showArrow="true" @click="go('device/detail', { id: 'sample-gateway' })" />
        <uni-list-item title="设备设置" note="名称 · 房间 · 共享" :clickable="true" :showArrow="true" @click="go('device/settings', { id: 'sample-child', name: '床边感应器', room: '卧室' })" />
      </uni-list></view>
    </view></view>
  </s-layout>
</template>
<script>
  import { goGuard } from '@/sheep/guard/demo';
  export default {
    data() {
      return {
        fields: [
          { key: '在线状态', value: '离线' },
          { key: '电量', value: '78%' },
          { key: '信号强度', value: '中' },
          { key: '工作模式', value: '夜间监测' },
          { key: '感应灵敏度', value: null },
          { key: '固件版本', value: 'v2.1.6' },
        ],
      };
    },
    methods: { go: goGuard },
  };
</script>
<style lang="scss">
  @import "@/sheep/guard/styles/page.scss";
  .demo-banner{display:flex;align-items:center;gap:7px;background:#FAF3E7;border:1rpx solid #E8D9BC;border-radius:12px;padding:9px 13px;margin-bottom:12px;}
  .demo-banner text{color:#8C704D;font-size:12px;line-height:18px;}
  .gt-panel{background:#FFFFFF;border:1rpx solid #E3E9E0;border-radius:20px;overflow:hidden;box-shadow:0 3px 14px rgba(35,59,50,.02);margin-bottom:14px;}
  .gt-list-panel{padding:4px 6px;}
  .gt-head{display:flex;align-items:center;gap:13px;}
  .gt-head-icon{width:46px;height:46px;border-radius:14px;background:#EAF1E8;display:flex;align-items:center;justify-content:center;flex-shrink:0;}
  .gt-head-img{width:27px;height:27px;}
  .gt-head-copy{flex:1;min-width:0;}
  .gt-name-row{display:flex;align-items:center;gap:8px;flex-wrap:wrap;}
  .gt-name{font-size:19px;font-weight:600;color:#233B32;line-height:27px;}
  .gt-cat-tag{background:#EAF1E8;color:#246A54;border-radius:999px;padding:3px 9px;font-size:11px;line-height:16px;}
  .gt-caption{display:block;font-size:12px;color:#6D7D74;margin-top:3px;}
  .gt-status{display:flex;align-items:center;gap:6px;color:#538A73;font-size:13px;flex-shrink:0;}
  .gt-status-off{color:#7E8A95;}
  .gt-status-dot{width:7px;height:7px;border-radius:50%;background:#5C9777;}
  .gt-status-dot-off{background:#9FAAB3;}
  .gt-tags{display:flex;gap:6px;flex-wrap:wrap;margin-top:14px;}
  .gt-tag{background:#EEF2EC;color:#6D7D74;border-radius:6px;padding:3px 8px;font-size:11px;line-height:17px;}
  .gt-offline-note{display:flex;align-items:flex-start;gap:7px;background:#FAF3E7;border:1rpx solid #E8D9BC;border-radius:12px;padding:10px 13px;margin-bottom:14px;}
  .gt-offline-note text{color:#8C704D;font-size:12px;line-height:19px;}
  .gt-section-heading{display:flex;align-items:baseline;justify-content:space-between;padding:20px 3px 12px;font-size:14px;line-height:22px;font-weight:600;color:#536B5B;}
  .gt-heading-note{font-size:11px;color:#98A198;font-weight:400;}
  .gt-kv{display:flex;align-items:center;justify-content:space-between;gap:16px;padding:11px 0;border-bottom:1rpx solid #EDF0F3;}
  .gt-kv:last-of-type{border-bottom:0;}
  .gt-kv-key{font-size:14px;color:#233B32;line-height:21px;flex-shrink:0;}
  .gt-kv-value{font-size:14px;color:#246A54;font-weight:500;line-height:21px;text-align:right;word-break:break-all;}
  .gt-kv-missing{color:#98A198;font-weight:400;}
  .gt-kv-note{display:flex;align-items:flex-start;gap:6px;margin-top:10px;background:#F4F6F2;border-radius:10px;padding:9px 11px;}
  .gt-kv-note text{color:#7A8980;font-size:11px;line-height:17px;}
</style>
