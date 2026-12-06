<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" :guardShowMenu="false" navbar="normal"
    color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{ color: '#F6F7F3' }" title="检测报告">
    <view class="guard-page">
      <view class="report-content">
        <template v-if="reportReady || (!apiMode && device && device.quick)">
          <view class="report-overview">
            <uni-card margin="0" spacing="0" padding="0" :is-shadow="false" :border="false">
              <view class="report-overview-content">
                <text class="report-title">{{ apiMode ? '体征概述' : '报告预览' }}</text>
                <text v-if="report?.createdAt" class="report-meta">检测于 {{ formatTime(report.createdAt) }}</text>
                <view v-if="primaryMetrics.length" class="report-metrics">
                  <view v-for="item in primaryMetrics" :key="item.key" class="report-metric">
                    <text class="report-metric-label">{{ item.label }}</text>
                    <view class="report-reading">
                      <text class="report-number">{{ item.value }}</text>
                      <text v-if="item.unit" class="report-unit">{{ item.unit }}</text>
                    </view>
                    <text v-if="item.explanation" class="report-metric-note">{{ item.explanation }}</text>
                  </view>
                </view>
              </view>
            </uni-card>
          </view>

          <view v-if="overviewItems.length || heartOverviewItems.length || healthSummary || supplierNotes.length" class="report-section">
            <uni-card title="报告概述" margin="0" spacing="0" padding="0" :is-shadow="false" :border="false">
              <view v-if="healthSummary" class="report-summary">
                <text class="report-interpretation-title">总体健康小结</text>
                <text class="report-note-text" selectable>{{ healthSummary }}</text>
              </view>
              <uni-list v-if="overviewItems.length" :border="false">
                <uni-list-item v-for="item in overviewItems" :key="item.key" :title="item.label" :note="item.explanation">
                  <template #footer><text class="report-detail-value">{{ item.unit ? item.value + ' ' + item.unit : item.value }}</text></template>
                </uni-list-item>
              </uni-list>
              <template v-if="heartOverviewItems.length">
                <text class="report-overview-heading">心脏评估</text>
                <uni-list :border="false">
                  <uni-list-item v-for="item in heartOverviewItems" :key="item.key" :title="item.label" :note="item.explanation">
                    <template #footer><text class="report-detail-value">{{ item.value }}</text></template>
                  </uni-list-item>
                </uni-list>
              </template>
              <view v-if="supplierNotes.length" class="report-interpretation">
                <text class="report-interpretation-title">供应商报告解读</text>
                <view v-for="note in supplierNotes" :key="note.key" class="report-note">
                  <text class="report-note-title">{{ note.label }}</text>
                  <text class="report-note-text" selectable>{{ note.value }}</text>
                </view>
              </view>
            </uni-card>
          </view>

          <view v-if="trendCharts.length" class="report-section">
            <uni-card title="体征趋势" margin="0" spacing="0" padding="0" :is-shadow="false" :border="false">
              <view v-for="chart in trendCharts" :key="chart.key">
                <text class="report-chart-title">{{ chart.label }}（次/分）</text>
                <s-guard-report-trend :samples="chart.samples" :color="chart.color" />
              </view>
            </uni-card>
          </view>

          <view v-if="detailSections.length" class="report-section">
            <uni-card title="报告明细" margin="0" spacing="0" padding="0" :is-shadow="false" :border="false">
              <uni-collapse>
                <uni-collapse-item v-for="section in detailSections" :key="section.title" :title="section.title">
                  <uni-list :border="false">
                    <uni-list-item v-for="item in section.items" :key="item.key" :title="item.label" :note="item.explanation">
                      <template #footer><text class="report-detail-value">{{ item.unit ? item.value + ' ' + item.unit : item.value }}</text></template>
                    </uni-list-item>
                  </uni-list>
                </uni-collapse-item>
              </uni-collapse>
            </uni-card>
          </view>

          <text v-if="apiMode && !primaryMetrics.length && !overviewItems.length && !heartOverviewItems.length && !trendCharts.length && !detailSections.length && !healthSummary && !supplierNotes.length"
            class="report-footnote">这份报告暂无可展示的指标。</text>
          <text class="report-footnote">检测结果由设备供应商提供，仅供参考。</text>
          <view v-if="reportNumber" class="report-section">
            <uni-list :border="false">
              <uni-list-item title="报告编号" :note="reportNumber" right-text="复制编号"
                clickable @click="copyReportNumber" />
            </uni-list>
          </view>
          <view v-if="externalReportUrl" class="report-section">
            <uni-list :border="false">
              <uni-list-item :title="externalActionLabel" note="查看供应商原报告"
                clickable show-arrow @click="openExternalReport" />
            </uni-list>
            <text v-if="showReportUrl" class="report-link" user-select>{{ externalReportUrl }}</text>
          </view>
        </template>
        <uni-load-more v-else-if="apiMode && loading && !report" status="loading"
          :content-text="{ contentrefresh: '正在读取检测报告' }" />
        <view v-else class="g-empty">
          <uni-icons type="info" :size="28" color="#527360" />
          <text class="g-title">{{ apiMode ? reportLabel : '没有可展示的报告' }}</text>
          <text v-if="error" class="g-subtitle">{{ error }}</text>
          <button v-if="apiMode && report?.reportStatus === 'FETCH_FAILED'" class="ss-reset-button g-primary"
            :disabled="loading" @tap="retryReport">重新获取报告</button>
          <button v-else-if="apiMode" class="ss-reset-button g-secondary" :disabled="loading" @tap="loadReport">刷新报告</button>
        </view>
      </view>
    </view>
  </s-layout>
</template>
<script>
  import { findDevice } from '@/sheep/guard/demo';
  import {
    deviceApiEnabled,
    DeviceApi,
    quickCheckLabels,
    formatDeviceTime,
  } from '@/sheep/guard/devices';
  const detailFields = {
    '心率': [
      ['minimum_heart_rate', '最低心率', '次/分'],
      ['maximum_heart_rate', '最高心率', '次/分'],
      ['baseline_heart_rate', '基准心率', '次/分'],
    ],
    '呼吸': [
      ['minimum_breath_rate', '最低呼吸频率', '次/分'],
      ['maximum_breath_rate', '最高呼吸频率', '次/分'],
      ['baseline_breath_rate', '基准呼吸频率', '次/分'],
    ],
    '心率变异性（HRV）': [
      ['hrv_interval_diff', '心跳间隔差'], ['mean_jj', '平均心跳间隔'],
      ['sdnn', 'SDNN'], ['rmssd', 'RMSSD'], ['pnn50', 'pNN50'],
      ['total_power', '总功率'], ['low_frequency', '低频功率'],
      ['high_frequency', '高频功率'], ['lf_hf_ratio', '低频与高频功率比'],
    ],
    '心脏评估': [
      ['in_range_analysis_index', '域内分析指数'], ['out_of_range_risk_index', '域外风险指数'],
      ['heart_tension_index', '心脏张力指数'], ['heart_regulation_index', '心脏调节指数'],
      ['cardiovascular_index', '心血管指数'],
    ],
    '自主神经评估': [
      ['autonomic_risk_classification', '风险分类'], ['autonomic_comprehensive_assessment', '综合评估'],
      ['autonomic_nervous_activity', '自主神经活性'], ['autonomic_nervous_balance', '自主神经平衡性'],
    ],
    '压力与疲劳': [
      ['anxiety_depression_classification', '焦虑抑郁分类'],
    ],
  };
  function reportItems(data, fields) {
    return fields.flatMap(([key, label, unit = '']) => {
      const entry = data?.[key];
      const value = entry && typeof entry === 'object' ? entry.value : entry;
      const explanation = typeof entry?.explanation === 'string' ? entry.explanation.trim() : '';
      if (typeof value === 'number' && Number.isFinite(value)) {
        return [{ key, label, value: Number.isInteger(value) ? String(value) : value.toFixed(2), unit, explanation }];
      }
      if (typeof value === 'string' && value.trim()) {
        const text = value.trim();
        const numeric = text.match(/^([+-]?(?:\d+(?:\.\d+)?|\.\d+))(\s*%)?$/);
        if (!numeric) return [{ key, label, value: text, unit: '', explanation }];
        const [number, suffix = ''] = numeric.slice(1);
        const rounded = number.includes('.') && Number.isFinite(Number(number)) ? Number(number).toFixed(2) : number;
        return [{ key, label, value: rounded + suffix, unit: suffix ? '' : unit, explanation }];
      }
      return [];
    });
  }
  function reportSections(data, groups) {
    return Object.entries(groups).map(([title, fields]) => ({
      title, items: reportItems(data, fields),
    })).filter((section) => section.items.length);
  }
  const pendingStates = ['WAITING_NOTICE', 'NOTICE_RECEIVED', 'FETCHING', 'FETCH_RETRY'];
  export default {
    data() {
      return {
        device: null,
        apiMode: deviceApiEnabled,
        sessionId: '',
        report: null,
        error: '',
        reportTimer: null,
        showReportUrl: false,
        visible: false,
        loading: false,
      };
    },
    onLoad(q) {
      this.sessionId = q.sessionId || '';
      if (!this.apiMode) this.device = findDevice(q.id);
    },
    onShow() {
      this.visible = true;
      if (this.apiMode) this.loadReport();
    },
    onHide() {
      this.visible = false;
      clearTimeout(this.reportTimer);
    },
    onUnload() {
      this.visible = false;
      clearTimeout(this.reportTimer);
    },
    computed: {
      reportReady() {
        return this.report?.reportStatus === 'REPORT_READY';
      },
      reportData() {
        if (this.apiMode) return this.reportReady ? this.report.reportData : null;
        if (!this.device?.quick) return null;
        return { average_heart_rate: this.device.heart, average_breath_rate: this.device.breath };
      },
      reportNumber() {
        if (!this.reportReady) return '';
        const value = this.reportData?.report_id || this.report?.reportId;
        return typeof value === 'string' ? value.trim() : '';
      },
      trendCharts() {
        const series = [
          ['heart_rate_data', '心率', '#246A54'],
          ['breath_rate_data', '呼吸频率', '#35698A'],
        ];
        return series.flatMap(([key, label, color]) => {
          const data = this.reportData?.[key];
          if (!Array.isArray(data)) return [];
          const samples = data.map((value) => {
            const parsed = typeof value === 'number' || (typeof value === 'string' && value.trim())
              ? Number(value) : NaN;
            return Number.isFinite(parsed) && parsed >= 0 ? parsed : null;
          });
          return samples.some(Number.isFinite) ? [{ key, label, color, samples }] : [];
        });
      },
      primaryMetrics() {
        return reportItems(this.reportData, [
          ['average_heart_rate', '平均心率', '次/分'],
          ['average_breath_rate', '平均呼吸频率', '次/分'],
        ]);
      },
      overviewItems() {
        return reportItems(this.reportData, [
          ['health_status_category', '供应商健康状况分类'],
          ['ai_health_score', '供应商 AI 综合评分'],
          ['autonomic_comprehensive_assessment', '自主神经综合评估'],
          ['anxiety_depression_classification', '焦虑抑郁分类'],
          ['data_validity', '数据有效性'],
          ['body_movement_count', '体动次数', '次'],
        ]);
      },
      heartOverviewItems() {
        return reportItems(this.reportData, [
          ['in_range_analysis_index', '域内分析指数'],
          ['out_of_range_risk_index', '域外风险指数'],
          ['cardiovascular_index', '心血管指数'],
        ]);
      },
      detailSections() {
        return reportSections(this.reportData, detailFields);
      },
      healthSummary() {
        return reportItems(this.reportData, [['ai_health_summary', '总体健康小结']])[0]?.value || '';
      },
      supplierNotes() {
        return reportItems(this.reportData, [
          ['ai_indicator_explanation', 'AI 分项说明'],
        ]);
      },
      externalReportUrl() {
        const url = this.report?.reportUrl;
        return typeof url === 'string' && /^https?:\/\/[^\s]+$/i.test(url) ? url : '';
      },
      externalActionLabel() {
        // #ifdef MP
        return '复制报告链接';
        // #endif
        // #ifndef MP
        return '在浏览器打开报告';
        // #endif
      },
      reportLabel() {
        return this.report
          ? quickCheckLabels[this.report.displayState] || '报告暂不可用'
          : this.error ? '报告读取失败' : '正在读取报告';
      },
    },
    methods: {
      formatTime: formatDeviceTime,
      copyReportNumber() {
        if (!this.reportNumber) return;
        uni.setClipboardData({
          data: this.reportNumber,
          success: () => uni.showToast({ title: '报告编号已复制', icon: 'success' }),
          fail: () => uni.showToast({ title: '复制失败，请重试', icon: 'none' }),
        });
      },
      openExternalReport() {
        const url = this.externalReportUrl;
        if (!url) return;
        this.showReportUrl = false;
        // #ifdef H5
        window.open(url, '_blank', 'noopener,noreferrer');
        // #endif
        // #ifdef APP-PLUS
        plus.runtime.openURL(url, () => { this.showReportUrl = true; });
        // #endif
        // #ifndef H5 || APP-PLUS
        uni.setClipboardData({
          data: url,
          success: () => uni.showModal({
            title: '报告链接已复制',
            content: '请打开手机浏览器，在地址栏粘贴链接后访问。',
            showCancel: false,
            confirmText: '知道了',
          }),
          fail: () => {
            this.showReportUrl = true;
            uni.showToast({ title: '请长按下方链接复制', icon: 'none' });
          },
        });
        // #endif
      },
      async loadReport() {
        if (!this.visible || this.loading) return;
        clearTimeout(this.reportTimer);
        this.error = '';
        if (!this.sessionId) {
          this.error = '缺少本次检测记录，请从检测记录进入';
          return;
        }
        await this.updateReport(() => DeviceApi.report(this.sessionId));
      },
      async retryReport() {
        if (this.loading || this.report?.reportStatus !== 'FETCH_FAILED') return;
        this.error = '';
        await this.updateReport(() => DeviceApi.retry(this.sessionId, this.report.version));
      },
      async updateReport(request) {
        this.loading = true;
        try {
          const report = await request();
          if (this.visible) this.report = report;
        } catch (error) {
          if (this.visible) this.error = error?.message || '报告读取失败';
        } finally {
          this.loading = false;
          this.scheduleReport();
        }
      },
      scheduleReport() {
        clearTimeout(this.reportTimer);
        if (
          this.visible &&
          pendingStates.includes(this.report?.reportStatus) &&
          !(this.report.lifecycleStatus === 'STOPPED' && this.report.reportStatus === 'WAITING_NOTICE')
        )
          this.reportTimer = setTimeout(() => {
            this.loadReport();
          }, 3000);
      },
    },
  };
</script>
<style lang="scss">
  @import '@/sheep/guard/styles/page.scss';

  .report-content { max-width: 480px; margin: 0 auto; padding: 12px 16px 32px; padding-bottom: calc(32px + env(safe-area-inset-bottom)); }
  .report-overview, .report-section { overflow: hidden; border: 1rpx solid #DCE8DD; border-radius: 16px; background: #FFF; }
  .report-overview-content { padding: 18px 16px; background: #E8F2E9; }
  .report-title { display: block; color: #233B32; font-size: 22px; font-weight: 700; }
  .report-meta { display: block; margin-top: 3px; color: #4E685A; font-size: 13px; }
  .report-metrics { display: flex; margin-top: 14px; }
  .report-metric { flex: 1; min-width: 0; padding: 11px 10px; border-radius: 12px; background: #FAFCF8; }
  .report-metric + .report-metric { margin-left: 8px; }
  .report-metric-label { display: block; color: #415D50; font-size: 13px; }
  .report-reading { display: flex; flex-wrap: wrap; align-items: baseline; color: #205F4B; }
  .report-number { font-size: 28px; font-weight: 700; overflow-wrap: anywhere; }
  .report-unit { margin-left: 4px; color: #4E685A; font-size: 12px; }
  .report-metric-note { display: block; margin-top: 5px; color: #4E685A; font-size: 12px; line-height: 1.55; }
  .report-section { margin-top: 14px; }
  .report-chart-title { display: block; padding: 9px 15px 2px; color: #355548; font-size: 14px; font-weight: 600; }
  .report-overview-heading { display: block; padding: 12px 15px 4px; border-top: 1rpx solid #E1EBE3; color: #233B32; font-size: 16px; font-weight: 700; }
  .report-detail-value { flex: 1; min-width: 0; max-width: 46%; margin-left: 10px; color: #246A54; font-size: 14px; text-align: right; word-break: break-word; }
  .report-interpretation { padding: 13px 15px 15px; border-top: 1rpx solid #E1EBE3; background: #F5F8F3; }
  .report-summary { margin: 3px 12px 5px; padding: 12px; border-radius: 12px; background: #EDF5ED; }
  .report-interpretation-title { display: block; color: #233B32; font-size: 16px; font-weight: 700; }
  .report-note { margin-top: 9px; }
  .report-note-title { display: block; color: #233B32; font-size: 14px; font-weight: 600; }
  .report-note-text { display: block; margin-top: 4px; color: #4E685A; white-space: pre-line; font-size: 14px; line-height: 1.65; }
  .report-footnote { display: block; margin: 13px 2px 0; color: #52695D; font-size: 13px; }
  .report-link { display: block; padding: 10px 13px; font-size: 13px; color: #246A54; word-break: break-all; }
</style>
