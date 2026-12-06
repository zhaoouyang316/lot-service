<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" navbar="normal" color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{color:'#F6F7F3'}" title="周期提醒">
    <view class="guard-page"><view class="g-content">
      <view class="demo-banner"><uni-icons type="info" :size="14" color="#8C704D" /><text>演示数据 · 不会提交真实业务</text></view>

      <view class="gr-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="18px">
        <view class="gr-head"><view class="gr-head-icon"><uni-icons type="notification" :size="22" color="#246A54" /></view><view class="gr-head-copy"><text class="gr-head-title">爸爸的周期提醒</text><text class="gr-head-caption">提醒按老人当地时间执行 · 调整需家人确认</text></view></view>
      </uni-card></view>

      <view class="gr-panel"><uni-card :is-shadow="false" :border="false" margin="0" spacing="0" padding="18px">
        <view class="gr-reminder" v-for="r in reminders" :key="r.id">
          <view class="gr-reminder-main">
            <view class="gr-reminder-title-row"><text class="gr-reminder-title">{{ r.title }}</text><view class="gr-reminder-time"><uni-icons type="compose" :size="12" color="#507660" /><text>{{ r.time }}</text></view></view>
            <text class="gr-reminder-note">{{ r.note }}</text>
            <view class="gr-reminder-stats">
              <text class="gr-reminder-stat">接收：{{ r.receiver }}</text>
              <text class="gr-reminder-stat">今日已提醒 {{ r.today.fired }} 次 · 已确认 {{ r.today.confirmed }} 次</text>
            </view>
          </view>
          <button class="ss-reset-button gr-reminder-action" @tap="adjust(r)"><text>调整</text></button>
        </view>
        <view class="gr-caution"><uni-icons type="info" :size="13" color="#8C704D" /><text>提醒确认 ≠ 实际服药：确认只表示家人已收到提醒，服药回执须由设备或本人反馈</text></view>
      </uni-card></view>

      <view class="gr-actions">
        <button class="ss-reset-button gr-primary" @tap="create"><uni-icons type="plus" :size="20" color="#FFFFFF" /><text class="gr-primary-label">新建提醒</text></button>
      </view>
      <text class="gr-footer-note">演示：新建/调整不会提交真实变更；提醒执行记录（投递/失败）后台可见。</text>
    </view></view>
  </s-layout>
</template>
<script>
  import { guardNotice } from '@/sheep/guard/demo';
  import { reminderState, addReminder } from '@/sheep/guard/brief';
  export default {
    computed: { reminders() { return reminderState.reminders; } },
    methods: {
      notice: guardNotice,
      adjust(reminder) { guardNotice('调整提醒（演示）', '「' + reminder.title + '」当前 ' + reminder.time + '。调整时间或内容需家人确认后生效，历史修改记录后台留痕。'); },
      create() {
        uni.showModal({
          title: '新建提醒', editable: true, placeholderText: '提醒标题（如：测血压）',
          success: ({ confirm, content }) => {
            const title = String(content || '').trim();
            if (!confirm) return;
            if (!title) { uni.showToast({ title: '请填写提醒标题', icon: 'none' }); return; }
            addReminder({ title, time: '每天 09:00', receiver: '李女士（管理员）' });
            uni.showToast({ title: '演示：已新建提醒', icon: 'none' });
          },
        });
      },
    },
  };
</script>
<style lang="scss">
  @import "@/sheep/guard/styles/page.scss";
  .demo-banner{display:flex;align-items:center;gap:7px;background:#FAF3E7;border:1rpx solid #E8D9BC;border-radius:12px;padding:9px 13px;margin-bottom:12px;}
  .demo-banner text{color:#8C704D;font-size:12px;line-height:18px;}
  .gr-panel{background:#FFFFFF;border:1rpx solid #E3E9E0;border-radius:20px;overflow:hidden;box-shadow:0 3px 14px rgba(35,59,50,.02);margin-bottom:14px;}
  .gr-head{display:flex;align-items:center;gap:13px;}
  .gr-head-icon{width:46px;height:46px;border-radius:14px;background:#EAF1E8;display:flex;align-items:center;justify-content:center;flex-shrink:0;}
  .gr-head-copy{flex:1;min-width:0;}
  .gr-head-title{display:block;font-size:19px;font-weight:600;color:#233B32;line-height:27px;}
  .gr-head-caption{display:block;font-size:12px;color:#6D7D74;margin-top:3px;}
  .gr-reminder{display:flex;align-items:center;gap:12px;padding:13px 0;border-bottom:1rpx solid #EDF0F3;}
  .gr-reminder:last-of-type{border-bottom:0;}
  .gr-reminder-main{flex:1;min-width:0;}
  .gr-reminder-title-row{display:flex;align-items:center;justify-content:space-between;gap:8px;flex-wrap:wrap;}
  .gr-reminder-title{font-size:16px;font-weight:600;color:#233B32;line-height:23px;}
  .gr-reminder-time{display:flex;align-items:center;gap:4px;color:#246A54;font-size:12px;line-height:18px;background:#EAF1E8;border-radius:999px;padding:3px 9px;}
  .gr-reminder-note{display:block;font-size:12px;color:#6D7D74;line-height:18px;margin-top:4px;}
  .gr-reminder-stats{margin-top:7px;}
  .gr-reminder-stat{display:block;font-size:11px;color:#98A198;line-height:17px;}
  .gr-reminder-action{min-width:64px;min-height:36px;border:1rpx solid #D1DFD1;border-radius:10px;background:#FFFFFF;color:#246A54;font-size:13px;line-height:20px;}
  .gr-caution{display:flex;align-items:flex-start;gap:7px;margin-top:14px;background:#FAF3E7;border-radius:10px;padding:10px 12px;}
  .gr-caution text{color:#8C704D;font-size:11px;line-height:17px;}
  .gr-actions{margin-top:20px;}
  .gr-primary{display:flex;align-items:center;justify-content:center;width:100%;min-height:52px;padding:14px 18px;border-radius:14px;line-height:24px;background:#246A54;color:#FFFFFF;}
  .gr-primary-label{font-size:16px;line-height:24px;font-weight:500;margin-left:9px;}
  .gr-footer-note{display:block;color:#98A198;font-size:11px;line-height:19px;margin-top:16px;text-align:center;}
</style>
