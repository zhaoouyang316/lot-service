<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}" title="帮助与客服">
    <view class="guard-page"><view class="g-content">
      <view class="demo-banner"><uni-icons type="info" :size="14" color="#8C704D" /><text>演示数据 · 不会提交真实业务</text></view>

      <view class="gh-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="20px">
        <view class="gh-head">
          <view class="gh-head-icon"><uni-icons type="headphones" :size="22" color="#246A54" /></view>
          <view class="gh-head-copy"><text class="gh-head-title">客服热线</text><text class="gh-head-caption">400-000-0000（演示号码） · 每天 9:00–21:00</text></view>
        </view>
        <view class="gh-hotline-actions">
          <button class="ss-reset-button gh-call" @tap="callHotline"><uni-icons type="phone" :size="18" color="#FFFFFF" /><text class="gh-call-label">拨打热线</text></button>
          <button class="ss-reset-button gh-ticket" @tap="go('service/aftercare')"><uni-icons type="compose" :size="17" color="#246A54" /><text class="gh-ticket-label">提交工单</text></button>
        </view>
      </uni-card></view>

      <view class="gh-section-heading"><text>常见问题</text><text class="gh-heading-note">点开查看，可跳转对应页面</text></view>
      <view class="gh-panel gh-faq-panel">
        <uni-collapse>
          <uni-collapse-item v-for="group in faqGroups" :key="group.title" :title="group.title">
            <view class="gh-faq-item" v-for="qa in group.items" :key="qa.q">
              <view class="gh-faq-q"><text class="gh-faq-q-badge">问</text><text class="gh-faq-q-text">{{ qa.q }}</text></view>
              <view class="gh-faq-a"><text class="gh-faq-a-badge">答</text><text class="gh-faq-a-text">{{ qa.a }}</text></view>
              <button v-if="qa.route" class="ss-reset-button gh-faq-link" @tap="go(qa.route, qa.routeQuery || {})"><text>{{ qa.routeLabel }}</text><uni-icons type="right" :size="13" color="#8B9890" /></button>
            </view>
          </uni-collapse-item>
        </uni-collapse>
      </view>

      <view class="gh-section-heading"><text>相关文档</text></view>
      <view class="gh-panel gh-doc-panel"><uni-list :border="false">
        <uni-list-item title="用户协议与隐私政策" note="权利义务与数据处理说明" :clickable="true" :showArrow="true" @click="go('legal/index')" />
        <uni-list-item title="售后与服务" note="工单、退款与回收进度" :clickable="true" :showArrow="true" @click="go('service/aftercare')" />
      </uni-list></view>
      <text class="gh-footer-note">演示：拨打与提问不会发起真实通话或转人工。</text>
    </view></view>
  </s-layout>
</template>
<script>
  import { goGuard, guardNotice } from '@/sheep/guard/demo';
  export default {
    data() {
      return {
        faqGroups: [
          {
            title: '设备与绑定',
            items: [
              { q: '如何给家里添加守护设备？', a: '进入「添加设备」，按两步流程先绑定主控设备，再绑定体征设备；支持扫描设备编号自动填入。', route: 'device/add', routeLabel: '前往添加设备' },
              { q: '设备显示离线怎么办？', a: '先检查设备电源与网络，再核对设备详情页的「最近上报时间」；离线期间展示的是最后一次记录，会明确标注。', route: 'device/list', routeLabel: '查看设备列表' },
              { q: '怎么给设备改名或换房间？', a: '在设备详情页进入「设备设置」，可修改名称与所在房间，也可以设置共享给哪些家人。', route: 'device/settings', routeQuery: { id: 'sample-bed', name: '智能睡测仪', room: '卧室' }, routeLabel: '查看设备设置' },
            ],
          },
          {
            title: '家书与消息',
            items: [
              { q: '语音家书最长能录多久？', a: '单条最长 3 分钟，超时会自动分段续录并提示，不会丢内容。', route: 'im/letters', routeLabel: '前往语音家书' },
              { q: '发错的消息能撤回吗？', a: '长按自己的消息气泡可选择撤回（5 分钟内）；「删除」则双方都看不到。', route: 'im/letters', routeLabel: '前往私聊查看' },
              { q: '家书消息会保留多久？', a: '默认保留 24 个月，可在「家书设置」调整为 12/18/24/36 个月。', route: 'im/settings', routeLabel: '前往家书设置' },
            ],
          },
          {
            title: '订阅与账单',
            items: [
              { q: '订阅怎么收费、会自动扣费吗？', a: '微信支付按月或按年预付（年 399/999/1999 三档）；不自动续费，到期前 7 天提醒。', route: 'service/plan', routeLabel: '查看套餐与收费' },
              { q: '到期后服务会立即停吗？', a: '不会：到期后有 7 天宽限期可补缴；之后软停服（不解绑设备），数据只读保留 30 天。', route: 'service/subscription', routeLabel: '查看当前订阅' },
            ],
          },
          {
            title: '隐私与数据',
            items: [
              { q: '家人能看到老人的健康数据吗？', a: '需要老人本人在中控屏完成知情确认后按范围共享；老人可逐项撤回，家属不能代为同意或关闭。', route: 'consent/index', routeLabel: '前往授权中心' },
              { q: '怎么导出我的数据或注销账号？', a: '数据导出每月限 3 次；账号注销与家庭退订分开处理，身故申报需人工审核。', route: 'privacy/data', routeLabel: '前往数据与注销' },
            ],
          },
        ],
      };
    },
    methods: {
      go: goGuard,
      callHotline() { guardNotice('拨打热线（演示）', '真实环境将拉起电话呼叫客服；当前为原型，不发起通话。'); },
    },
  };
</script>
<style lang="scss">
  @import "@/sheep/guard/styles/page.scss";
  .demo-banner{display:flex;align-items:center;gap:7px;background:#FAF3E7;border:1rpx solid #E8D9BC;border-radius:12px;padding:9px 13px;margin-bottom:12px;}
  .demo-banner text{color:#8C704D;font-size:12px;line-height:18px;}
  .gh-panel{background:#FFFFFF;border:1rpx solid #E3E9E0;border-radius:20px;overflow:hidden;box-shadow:0 3px 14px rgba(35,59,50,.02);margin-bottom:4px;}
  .gh-doc-panel{padding:2px 6px;}
  .gh-head{display:flex;align-items:center;gap:13px;}
  .gh-head-icon{width:46px;height:46px;border-radius:14px;background:#EAF1E8;display:flex;align-items:center;justify-content:center;flex-shrink:0;}
  .gh-head-copy{flex:1;min-width:0;}
  .gh-head-title{display:block;font-size:19px;font-weight:600;color:#233B32;line-height:27px;}
  .gh-head-caption{display:block;font-size:12px;color:#6D7D74;margin-top:3px;}
  .gh-hotline-actions{display:flex;gap:10px;margin-top:16px;}
  .gh-call{flex:1.4;display:flex;align-items:center;justify-content:center;gap:8px;min-height:48px;border-radius:14px;background:#246A54;color:#FFFFFF;}
  .gh-call-label{font-size:15px;line-height:22px;font-weight:500;}
  .gh-ticket{flex:1;display:flex;align-items:center;justify-content:center;gap:7px;min-height:48px;border:1rpx solid #D1DFD1;border-radius:14px;background:#FFFFFF;color:#246A54;}
  .gh-ticket-label{font-size:15px;line-height:22px;}
  .gh-section-heading{display:flex;align-items:baseline;justify-content:space-between;padding:20px 3px 12px;font-size:14px;line-height:22px;font-weight:600;color:#536B5B;}
  .gh-heading-note{font-size:11px;color:#98A198;font-weight:400;}
  .gh-faq-panel{padding:4px 14px 10px;}
  .gh-faq-item{padding:12px 2px 14px;border-bottom:1rpx solid #EDF0F3;}
  .gh-faq-item:last-of-type{border-bottom:0;}
  .gh-faq-q{display:flex;align-items:flex-start;gap:8px;}
  .gh-faq-q-badge{flex-shrink:0;width:19px;height:19px;line-height:19px;text-align:center;border-radius:6px;background:#EAF1E8;color:#246A54;font-size:11px;}
  .gh-faq-q-text{flex:1;min-width:0;font-size:15px;font-weight:600;color:#233B32;line-height:22px;}
  .gh-faq-a{display:flex;align-items:flex-start;gap:8px;margin-top:9px;}
  .gh-faq-a-badge{flex-shrink:0;width:19px;height:19px;line-height:19px;text-align:center;border-radius:6px;background:#F1F5EF;color:#6D7D74;font-size:11px;}
  .gh-faq-a-text{flex:1;min-width:0;font-size:13px;color:#536B5B;line-height:20px;}
  .gh-faq-link{display:flex;align-items:center;justify-content:space-between;gap:6px;min-height:40px;margin-top:10px;background:#F4F8F3;border-radius:10px;padding:8px 12px;color:#246A54;font-size:13px;}
  .gh-footer-note{display:block;color:#98A198;font-size:11px;line-height:19px;margin-top:16px;text-align:center;}
</style>
