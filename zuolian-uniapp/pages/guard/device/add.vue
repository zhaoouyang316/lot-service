<template>
  <s-layout menuScope="guard" :onShareAppMessage="false" :guardShowMenu="false" navbar="normal"
    color="#233B32" navbarBackgroundColor="#F6F7F3" :bgStyle="{ color: '#F6F7F3' }" title="添加设备">
    <view class="guard-page ga-page">
      <view class="ga-content">
        <view class="ga-identify">
          <uni-card margin="0" spacing="0" padding="20px" :is-shadow="false" :border="false">
            <text class="ga-identify-title">识别设备</text>
            <text class="ga-identify-hint">设备编号通常印在设备背面或底部的标签上。</text>
            <uni-forms :model-value="deviceForm" label-position="top">
              <uni-forms-item name="deviceId" label="设备编号">
                <view class="ga-device-input" :class="{ 'ga-device-input-focused': deviceInputFocused }">
                  <uni-easyinput v-model="deviceForm.deviceId" placeholder="请输入设备编号"
                    placeholder-style="color: #586E62; font-size: 15px;"
                    :input-border="false" :maxlength="64" :disabled="binding" :styles="inputStyles"
                    primary-color="#246A54" confirm-type="next"
                    @focus="deviceInputFocused = true" @blur="deviceInputFocused = false" @confirm="submit" />
                </view>
              </uni-forms-item>
            </uni-forms>
            <button class="ss-reset-button ga-primary ga-continue" hover-class="ga-primary-pressed"
              :loading="binding" :disabled="binding" @tap="submit">
              {{ binding ? '正在识别…' : '下一步' }}
            </button>
          </uni-card>
          <!-- #ifndef H5 -->
          <uni-list :border="false">
            <uni-list-item title="扫一扫" note="扫描设备标签上的二维码或条形码"
              :extra-icon="{ type: 'scan', color: '#246A54', size: '23' }" show-extra-icon
              show-arrow clickable :disabled="binding" @click="scan('device')" />
          </uni-list>
          <!-- #endif -->
        </view>
      </view>
    </view>

    <su-popup :show="sheetVisible" type="bottom" :round="24" backgroundColor="#FFFFFF"
      :is-mask-click="!confirming && !hubBinding" @close="closeSheet">
      <view class="ga-sheet">
        <view class="ga-sheet-heading">
          <text class="ga-sheet-step">第 2 步</text>
          <button class="ss-reset-button ga-close" :disabled="confirming || hubBinding"
            aria-label="关闭选择守护对象" @tap="closeSheet">
            <uni-icons type="closeempty" :size="20" color="#52705F" />
          </button>
        </view>
        <text class="ga-sheet-title">这台设备给谁使用？</text>
        <view v-if="bound" class="ga-device-pill">
          <uni-icons type="checkbox-filled" :size="16" color="#246A54" />
          <text>{{ bound.protocolType === 'yunfan' ? '云帆跌倒雷达 · ' : '' }}{{ bound.deviceName || ('设备 ' + bound.deviceId) }}</text>
        </view>

        <view v-if="loadingSubjects" class="ga-subject-state">正在读取守护对象…</view>
        <button v-else-if="subjectsError" class="ss-reset-button ga-subject-state ga-reload" @tap="loadSubjects">
          <uni-icons type="refreshempty" :size="16" color="#246A54" />
          <text>加载失败，点击重试</text>
        </button>
        <view v-else-if="!subjects.length" class="ga-subject-state">还没有守护对象，可在下方创建。</view>
        <scroll-view v-else scroll-y class="ga-subject-list"
          :style="{ height: Math.min(subjects.length, 3) * 51 + 'px' }">
          <button v-for="item in subjects" :key="item.subjectId" class="ss-reset-button ga-subject-item"
            :class="{ 'ga-subject-selected': selectedSubject === item.subjectId }"
            :disabled="confirming || hubBinding || creating" @tap="selectedSubject = item.subjectId">
            <view class="ga-subject-avatar"><uni-icons type="person" :size="16" color="#246A54" /></view>
            <text class="ga-subject-name">{{ item.name }}</text>
            <text v-if="!item.hubDeviceId" class="ga-subject-hubless">未绑主控</text>
            <uni-icons :type="selectedSubject === item.subjectId ? 'checkbox-filled' : 'circle'"
              :size="20" :color="selectedSubject === item.subjectId ? '#246A54' : '#81958A'" />
          </button>
        </scroll-view>

        <text class="ga-form-label ga-create-label">新建守护对象</text>
        <view class="ga-create">
          <view class="ga-device-input ga-create-field">
            <uni-easyinput v-model="newSubjectName" placeholder="例如：爸爸" :maxlength="64"
              placeholder-style="color: #586E62; font-size: 15px;" :input-border="false"
              :styles="inputStyles" :disabled="creating || confirming || hubBinding" primary-color="#246A54"
              @confirm="createSubject" />
          </view>
          <button class="ss-reset-button ga-create-btn"
            :disabled="creating || confirming || hubBinding || loadingSubjects || !newSubjectName.trim()" @tap="createSubject">
            {{ creating ? '创建中…' : '创建' }}
          </button>
        </view>
        <!-- 2026-11-17 新建守护可选同绑主控（user rule：不强制，可后补） -->
        <view class="ga-create ga-hub-create">
          <view class="ga-device-input ga-create-field">
            <uni-easyinput v-model="newSubjectHub" placeholder="主控设备编号（可选）" :maxlength="64"
              placeholder-style="color: #586E62; font-size: 14px;" :input-border="false"
              :styles="inputStyles" :disabled="creating || confirming || hubBinding" primary-color="#246A54"
              @confirm="createSubject" />
          </view>
          <!-- #ifndef H5 -->
          <button class="ss-reset-button ga-create-btn ga-hub-scan" :disabled="creating || confirming || hubBinding" @tap="scan('newHub')">
            <uni-icons type="scan" :size="18" color="#246A54" />
          </button>
          <!-- #endif -->
        </view>
        <button class="ss-reset-button ga-primary ga-bind" hover-class="ga-primary-pressed"
          :disabled="confirming || hubBinding || creating || loadingSubjects || subjectsError || !selectedSubject" @tap="confirmBind">
          {{ confirming ? '正在绑定…' : '确认绑定' }}
        </button>
        <!-- 2026-11-17 409 就地引导（user rule：不 toast 了事，直接列出主控输入框）：绑定成功后
             bindHubAndContinue 自动重试绑定，走完完整流程 -->
        <view v-if="hubBlockVisible" class="ga-hub-block">
          <text class="ga-hub-label">绑定主控设备</text>
          <text class="ga-hub-hint">该守护对象还没有主控设备。输入或扫描主控设备编号，绑定后自动继续。</text>
          <view class="ga-create">
            <view class="ga-device-input ga-create-field">
              <uni-easyinput v-model="hubSerial" placeholder="主控设备编号" :maxlength="64"
                placeholder-style="color: #586E62; font-size: 15px;" :input-border="false"
                :styles="inputStyles" :disabled="hubBinding" primary-color="#246A54"
                @confirm="bindHubAndContinue" />
            </view>
            <!-- #ifndef H5 -->
            <button class="ss-reset-button ga-create-btn ga-hub-scan" :disabled="hubBinding" @tap="scan('bindHub')">
              <uni-icons type="scan" :size="18" color="#246A54" />
            </button>
            <!-- #endif -->
          </view>
          <button class="ss-reset-button ga-primary ga-bind" hover-class="ga-primary-pressed"
            :disabled="hubBinding || !hubSerial.trim()" @tap="bindHubAndContinue">
            {{ hubBinding ? '正在绑定…' : '绑定主控并继续' }}
          </button>
        </view>
      </view>
    </su-popup>
  </s-layout>
</template>
<script>
  import { DeviceApi, deviceApiEnabled } from '@/sheep/guard/devices';
  import { goGuard, guardNotice } from '@/sheep/guard/demo';
  // 2026-11-05 two-step bind flow (07 design, K1-K5 confirmed). Failures toast the server
  // message only; never fall back to demo data.
  // 2026-11-06 device IDs may contain letters (e.g. Z4U524060063); input is text, only non-empty is checked.
  // Scan keeps the raw text; bind sends the label serial and receives the platform id back.
  // 2026-11-14 unified bind rule (server-enforced, App keeps minimal per user rule): binding a control-hub
  // device sets the subject's hub (先绑定主控设备ID); a normal device requires the subject to already have
  // a hub. The list marks hub-less subjects only; no client pre-check (binding a hub IS the way to set
  // it, a pre-check would wrongly block that).
  // 2026-11-17 self-service hub binding (user rule: hub 不强制、可后补)：the 409 no longer just toasts —
  // the sheet expands an in-place hub input (scan or type, /guard/subject/bind-hub) and retries the bind
  // automatically; the create form takes an optional hub serial bound right after creation.
  export default {
    data() {
      return {
        deviceApiEnabled, deviceForm: { deviceId: '' }, deviceInputFocused: false, binding: false, bound: null,
        sheetVisible: false, subjects: [], selectedSubject: null, presetSubject: null,
        loadingSubjects: false, subjectsError: false,
        newSubjectName: '', creating: false, confirming: false,
        newSubjectHub: '', hubBlockVisible: false, hubSerial: '', hubBinding: false,
        inputStyles: { disableColor: '#F6F8F4', borderColor: '#DDE6DC', color: '#233B32' },
      };
    },
    // 2026-12-02 主控详情「绑定新子设备」入口：subjectId 预选守护对象（仍可改选）
    onLoad(query) { this.presetSubject = query?.subjectId || null; },
    methods: {
      scan(target) {
        if (this.binding || this.hubBinding) return;
        if (typeof uni.scanCode !== 'function') {
          uni.showToast({ title: '请手动输入设备编号', icon: 'none' });
          return;
        }
        uni.scanCode({
          scanType: ['qrCode', 'barCode'],
          success: (res) => {
            const text = String(res.result || '').trim();
            if (!text || text.length > 64) {
              uni.showToast({ title: '未识别到设备编号，请手动输入', icon: 'none' });
              return;
            }
            // 2026-11-17 target: 'device'（step-1 设备）/ 'newHub'（新建守护的主控）/ 'bindHub'（409 引导区）。
            if (target === 'newHub') this.newSubjectHub = text;
            else if (target === 'bindHub') this.hubSerial = text;
            else this.deviceForm.deviceId = text;
          },
          fail: (error) => {
            if (!/cancel/i.test(error?.errMsg || '')) {
              uni.showToast({ title: '扫码未成功，请手动输入', icon: 'none' });
            }
          },
        });
      },
      async submit() {
        if (this.binding) return;
        // 2026-11-17 strip the printed "S/N:" label prefix before querying (case and full-width
        // colon tolerated; a real serial never contains '/', so the anchor is safe). Covers both
        // manual input and scan backfill — bind then matches external_device_id with the raw serial.
        const id = this.deviceForm.deviceId.trim().replace(/^s\/n\s*[:：]?\s*/i, '');
        if (!id) { uni.showToast({ title: '请输入设备编号', icon: 'none' }); return; }
        if (!this.deviceApiEnabled) { guardNotice('演示模式', '当前为添加流程演示，开启真实模式后可绑定设备。'); return; }
        this.binding = true;
        try {
          this.bound = await DeviceApi.bind(id);
          uni.hideKeyboard();
          // 2026-11-17 weisensing route: the member<->device bind already persisted on the server;
          // BLE provisioning (Wi-Fi/server via 0x88/0x89) and the subject pick happen there.
          // 2026-11-25 起默认走厂商 ws 直译页（ble-provision-ws）做 A/B 对照；
          // 想回增强版「维森1.0」把 BLE_PROVISION_PAGE 改回 'ble-provision' 即可。
          if (this.bound && this.bound.protocolType === 'weisensing') {
            uni.redirectTo({
              url: '/pages/guard/device/' + 'ble-provision-ws' + '?deviceId=' + encodeURIComponent(this.bound.deviceId) +
                '&deviceName=' + encodeURIComponent(this.bound.deviceName || '') +
                '&serialNo=' + encodeURIComponent(id) +
                (this.presetSubject ? '&subjectId=' + encodeURIComponent(this.presetSubject) : ''),
            });
            return;
          }
          // 云帆（2026-11-26 user rule）：首次添加先走蓝牙配网（Beken BK 协议，
          // 「BK BLE WIFI」APP 同协议），配网成功后在配网页内完成守护对象绑定（三步式，同维森流程）。
          if (this.bound && this.bound.protocolType === 'yunfan') {
            uni.redirectTo({
              url: '/pages/guard/device/ble-yunfan?mode=add&deviceId=' + encodeURIComponent(this.bound.deviceId) +
                '&deviceName=' + encodeURIComponent(this.bound.deviceName || '') +
                '&serialNo=' + encodeURIComponent(id) +
                (this.presetSubject ? '&subjectId=' + encodeURIComponent(this.presetSubject) : ''),
            });
            return;
          }
          this.openSheet();
        } catch (error) {
          uni.showToast({ title: error.message || '添加设备失败', icon: 'none' });
        } finally { this.binding = false; }
      },
      openSheet() {
        this.sheetVisible = true;
        this.selectedSubject = null;
        // Pre-fill the backend default name: creating untouched yields 我的守护 (duplicate name still 409s, rename then).
        this.newSubjectName = '我的守护';
        this.newSubjectHub = '';
        this.hubBlockVisible = false;
        this.hubSerial = '';
        this.loadSubjects();
      },
      closeSheet() { if (!this.confirming && !this.hubBinding) this.sheetVisible = false; },
      async loadSubjects() {
        if (this.loadingSubjects) return;
        this.loadingSubjects = true;
        this.subjectsError = false;
        try {
          const response = await DeviceApi.mySubjectList();
          this.subjects = response?.list || [];
          if (this.presetSubject && !this.selectedSubject && this.subjects.some(s => s.subjectId === this.presetSubject))
            this.selectedSubject = this.presetSubject;
        } catch (error) {
          this.subjects = [];
          this.subjectsError = true;
        } finally { this.loadingSubjects = false; }
      },
      async createSubject() {
        if (this.creating || this.confirming || this.loadingSubjects) return;
        const name = String(this.newSubjectName || '').trim();
        if (!name) { uni.showToast({ title: '请输入角色名称', icon: 'none' }); return; }
        // 2026-11-17 可选同绑主控：S/N: 前缀剥离与 step-1 同规则（真实序列号不含 '/'，锚点安全）。
        const hub = String(this.newSubjectHub || '').trim().replace(/^s\/n\s*[:：]?\s*/i, '');
        this.creating = true;
        try {
          const created = await DeviceApi.createSubject(name);
          this.newSubjectName = '';
          // 主控绑定失败不回滚守护对象（user rule：可后补）：提示区分两步结果。
          if (hub && created && created.subjectId) {
            try {
              await DeviceApi.bindSubjectHub(created.subjectId, hub);
              this.newSubjectHub = '';
            }
            catch (error) {
              uni.showToast({ title: '守护对象已创建；主控绑定失败：' + (error.message || '可稍后补绑'), icon: 'none' });
            }
          }
          await this.loadSubjects();
          if (created && created.subjectId) this.selectedSubject = created.subjectId;
        } catch (error) {
          uni.showToast({ title: error.message || '创建失败', icon: 'none' });
        } finally { this.creating = false; }
      },
      async confirmBind() {
        if (this.confirming || this.creating || this.loadingSubjects || this.subjectsError ||
            !this.selectedSubject || !this.bound) return;
        this.confirming = true;
        let needsHub = false;
        // Reuse the serial already entered; retry device binding once after the hub is bound.
        const subjectId = this.selectedSubject;
        const deviceId = this.bound.deviceId;
        const hub = String(this.hubSerial || this.newSubjectHub || this.deviceForm.deviceId || '')
          .trim().replace(/^s\/n\s*[:：]?\s*/i, '');
        try {
          try {
            await DeviceApi.bindSubjectDevice(deviceId, subjectId);
          } catch (error) {
            if (!/未绑定主控/.test(error?.message || '')) throw error;
            needsHub = true;
            this.hubSerial = hub;
            if (!hub) throw error;
            await DeviceApi.bindSubjectHub(subjectId, hub);
            await DeviceApi.bindSubjectDevice(deviceId, subjectId);
          }
          this.sheetVisible = false;
          this.hubBlockVisible = false;
          this.hubSerial = '';
          // 云帆设备已由用户 AP 配网连入（无需小程序配网步骤），识别提示区分（设计 03 §5）
          uni.showToast({ title: this.bound?.protocolType === 'yunfan' ? '云帆跌倒雷达已添加' : '添加完成', icon: 'success' });
          setTimeout(() => goGuard('device/list'), 400);
        } catch (error) {
          // Keep the attempted serial for correction; never ask for the same ID again on success.
          if (needsHub) this.hubBlockVisible = true;
          uni.showToast({ title: error.message || '绑定失败', icon: 'none' });
        } finally { this.confirming = false; }
      },
      async bindHubAndContinue() {
        if (this.hubBinding || this.confirming || !this.selectedSubject || !this.bound) return;
        const serial = String(this.hubSerial || '').trim().replace(/^s\/n\s*[:：]?\s*/i, '');
        if (!serial) { uni.showToast({ title: '请输入主控设备编号', icon: 'none' }); return; }
        this.hubBinding = true;
        try {
          await DeviceApi.bindSubjectHub(this.selectedSubject, serial);
          this.hubSerial = '';
          uni.showToast({ title: '主控已绑定', icon: 'success' });
          // 绑完自动重试，走完完整流程（HubBlock 收起与成功收尾由 confirmBind 处理）。
          await this.confirmBind();
        } catch (error) {
          uni.showToast({ title: error.message || '主控绑定失败', icon: 'none' });
        } finally { this.hubBinding = false; }
      },
    },
  };
</script>
<style lang="scss">
  @import '@/sheep/guard/styles/page.scss';

  .ga-content { max-width: 480px; margin: 0 auto; padding: 12px 16px 32px; padding-bottom: calc(32px + env(safe-area-inset-bottom)); }
  .ga-identify { overflow: hidden; border: 1rpx solid #DDE7DC; border-radius: 18px; background: #FFF; }
  .ga-identify-title { display: block; color: #233B32; font-size: 22px; font-weight: 700; line-height: 1.35; }
  .ga-identify-hint { display: block; margin: 6px 0 18px; color: #52695D; font-size: 14px; line-height: 1.5; }
  .ga-device-input {
    display: flex;
    flex-direction: column;
    justify-content: center;
    min-height: 52px;
    padding: 0 11px;
    border: 1px solid #7E9687;
    border-radius: 12px;
    background: #F3F7F2;
  }
  .ga-device-input-focused {
    border-color: #246A54;
    background: #F7FBF6;
    box-shadow: 0 0 0 2px #DCECE2;
  }
  .ga-form-label { display: block; margin: 12px 0 6px; color: #415D50; font-size: 13px; font-weight: 600; }
  .ga-page .ga-primary, .ga-sheet .ga-primary {
    display: flex; align-items: center; justify-content: center;
    width: 100%; min-height: 52px; margin-top: 14px; padding: 10px 14px;
    border-radius: 12px; background: #205F4B; color: #FFF; font-size: 17px; font-weight: 700;
  }
  .ga-page .ga-primary-pressed, .ga-sheet .ga-primary-pressed { background: #194F3D; }
  .ga-page .ga-continue { margin-top: 0; }
  .ga-page button[disabled], .ga-sheet button[disabled] { opacity: .52; }
  .ga-page .ga-primary[disabled], .ga-sheet .ga-primary[disabled] { opacity: 1; background: #DBE8DF; color: #486154; }
  .ga-sheet { box-sizing: border-box; max-width: 480px; margin: 0 auto; padding: 12px 20px 18px; color: #233B32; }
  .ga-sheet-heading { display: flex; justify-content: space-between; align-items: center; }
  .ga-sheet-step { color: #246A54; font-size: 13px; font-weight: 700; }
  .ga-close { display: flex; width: 44px; height: 44px; align-items: center; justify-content: center; }
  .ga-sheet-title { display: block; font-size: 22px; line-height: 1.4; font-weight: 700; }
  .ga-device-pill { display: flex; align-items: center; align-self: flex-start; margin-top: 9px; color: #4A6556; font-size: 13px; }
  .ga-device-pill text { margin-left: 6px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .ga-subject-list, .ga-subject-state { margin-top: 14px; box-sizing: border-box; border-radius: 12px; background: #F4F7F2; }
  .ga-subject-state { display: flex; align-items: center; justify-content: center; min-height: 52px; padding: 10px; color: #52695D; font-size: 13px; }
  .ga-sheet .ga-reload { width: 100%; color: #246A54; }
  .ga-reload text { margin-left: 6px; }
  .ga-sheet .ga-subject-item { display: flex; align-items: center; width: 100%; height: 51px; padding: 0 12px; text-align: left; box-sizing: border-box; border-bottom: 1rpx solid #E6EEE6; }
  .ga-sheet .ga-subject-selected { background: #E5F1E7; }
  .ga-subject-avatar { width: 28px; height: 28px; flex-shrink: 0; display: flex; align-items: center; justify-content: center; border-radius: 50%; background: #FFF; }
  .ga-subject-name { flex: 1; min-width: 0; margin: 0 8px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-size: 15px; font-weight: 500; }
  .ga-subject-hubless { flex-shrink: 0; margin-right: 4px; padding: 2px 7px; border-radius: 6px; background: #F1EEE2; color: #8A7B3D; font-size: 11px; font-weight: 600; }
  .ga-create-label { margin-top: 14px; }
  .ga-create { display: flex; align-items: stretch; }
  .ga-hub-create { margin-top: 8px; }
  .ga-sheet .ga-hub-scan { display: flex; align-items: center; justify-content: center; min-width: 52px; }
  .ga-hub-block { margin-top: 14px; padding: 14px; border: 1rpx solid #E4D9C0; border-radius: 12px; background: #FFF9EF; }
  .ga-hub-label { display: block; margin: 0 0 4px; color: #8A6A3D; font-size: 13px; font-weight: 600; }
  .ga-hub-hint { display: block; margin: 0 0 10px; color: #8A7B3D; font-size: 12px; line-height: 1.6; }
  .ga-create-field { flex: 1; min-width: 0; box-sizing: border-box; }
  .ga-sheet .ga-create-btn { flex-shrink: 0; min-width: 64px; padding: 0 12px; margin-left: 8px; border: 1px solid #B4CABA; border-radius: 12px; background: #E8F0E9; color: #246A54; font-size: 14px; font-weight: 600; }
</style>
