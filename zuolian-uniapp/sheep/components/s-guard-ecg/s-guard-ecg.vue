<template>
  <view class="ecg-wrap" :class="{ 'ecg-pending': !canvasReady }" :style="{ height: height + 'px' }">
    <canvas :id="cid" :canvas-id="cid" type="2d" class="ecg-canvas" />
  </view>
</template>

<script setup>
  // 心电监护风格走势图：value 每变化一次落一个点，画布匀速左移形成“走纸”感（网格随波形同速滚动）。
  // 波形由真实数值序列归一化绘制，不伪造数据：数值稳定时是平线滚动，体动 0/1 跳变呈现类 QRS 尖峰。
  // 微信小程序走同层渲染 canvas type=2d（旧 canvas 是原生组件层级最高，会盖住页面 fixed 头部与弹窗）；
  // 其余端（H5）走 createCanvasContext 兼容路径（无层级问题）。两端绘制 API 兼容，仅提交方式不同。
  import { getCurrentInstance, onMounted, onUnmounted, ref, watch } from 'vue';

  const props = defineProps({
    value: { type: [Number, String], default: null },
    color: { type: String, default: '#246A54' },
    height: { type: Number, default: 36 },
    animate: { type: Boolean, default: true },
    // 数据来源切换时（如首页切换守护对象）传入新值，波形重新开始，避免不同对象的数值混在一条曲线上。
    resetKey: { type: [String, Number], default: null },
    // 固定量程上限（>0 启用）：已知值域的量（如云帆活动量 0~100）用固定刻度替代自动归一化，
    // 波形纵向位置有绝对意义（0=底部、scaleMax=顶部），跨时间可读；默认 0 保持自动归一化不变。
    scaleMax: { type: Number, default: 0 },
    // 静息参考带上限（需 scaleMax>0）：0~restBand 值域画淡色底带，一眼看出「没人在动」。
    // 云帆活动量按 0~20 静息带（设计 03 §7 增强 1）。默认 0 不画。
    restBand: { type: Number, default: 0 },
  });

  const cid = 'ecg' + Math.random().toString(36).slice(2, 9);
  const instance = getCurrentInstance();
  const canvasReady = ref(false);
  // 内部绘制状态无需触发视图更新，全部使用普通变量。
  let ctx = null;
  let legacy = false;
  let cw = 0;
  let ch = 0;
  let timer = null;
  let initTimer;
  let disposed = false;
  let points = [];
  let gridPhase = 0;

  const STEP = 4; // 相邻数据点横距（px）
  const SPEED = 1.2; // 每 tick 左移距离（px）
  const TICK = 160; // 动画帧间隔（ms）
  const GRID = 16; // 走纸网格间距（px）

  function drawFrame() {
    if (!ctx || !cw) return;
    ctx.clearRect(0, 0, cw, ch);
    computeScale();
    drawGrid();
    drawRestBand();
    drawWave();
    if (legacy) ctx.draw();
  }

  // 纵向刻度：scaleMax>0 固定量程（绝对刻度），否则按可见点自动归一化（原行为）。
  let plotMin = 0;
  let plotMax = 1;
  function computeScale() {
    if (props.scaleMax > 0) {
      plotMin = 0;
      plotMax = props.scaleMax;
      return;
    }
    let min = Infinity;
    let max = -Infinity;
    for (const p of points) {
      if (p.v < min) min = p.v;
      if (p.v > max) max = p.v;
    }
    if (min === max) {
      min -= 1;
      max += 1;
    } else {
      const pad = (max - min) * 0.15;
      min -= pad;
      max += pad;
    }
    plotMin = min;
    plotMax = max;
  }

  function yOf(v) {
    return ch - ch * (0.16 + (0.68 * (v - plotMin)) / (plotMax - plotMin));
  }

  // 静息参考带（scaleMax 固定量程下生效）：restBand 以下值域的淡色底带。
  function drawRestBand() {
    if (!(props.scaleMax > 0) || !(props.restBand > 0)) return;
    const yTop = yOf(Math.min(props.restBand, props.scaleMax));
    const yBottom = yOf(0);
    if (yBottom <= yTop) return;
    ctx.fillStyle = 'rgba(83,138,115,.08)';
    ctx.fillRect(0, yTop, cw, yBottom - yTop);
  }

  function drawGrid() {
    ctx.strokeStyle = 'rgba(83,138,115,.16)';
    ctx.lineWidth = 0.5;
    ctx.beginPath();
    ctx.moveTo(0, ch / 2);
    ctx.lineTo(cw, ch / 2);
    ctx.stroke();
    // 竖线相位随波形同速左移，产生整张“图纸”在走的错觉。
    const start = ((-gridPhase % GRID) + GRID) % GRID;
    for (let x = start; x < cw; x += GRID) {
      ctx.beginPath();
      ctx.moveTo(x, 2);
      ctx.lineTo(x, ch - 2);
      ctx.stroke();
    }
  }

  function drawWave() {
    if (!points.length) return;
    ctx.lineWidth = 1.5;
    ctx.strokeStyle = props.color;
    ctx.beginPath();
    points.forEach((p, i) => {
      const y = yOf(p.v);
      if (i) ctx.lineTo(p.x, y);
      else {
        // 首个点向前补一小段平线，避免只有一个数据点时孤点无波形。
        ctx.moveTo(Math.max(0, p.x - 10), y);
        ctx.lineTo(p.x, y);
      }
    });
    ctx.stroke();
    const last = points[points.length - 1];
    ctx.fillStyle = props.color;
    ctx.beginPath();
    ctx.arc(last.x, yOf(last.v), 2.2, 0, Math.PI * 2);
    ctx.fill();
  }

  function tick() {
    for (const p of points) p.x -= SPEED;
    while (points.length && points[0].x < -STEP) points.shift();
    gridPhase = (gridPhase + SPEED) % GRID;
    drawFrame();
    if (!points.length) stop();
  }

  function pushValue(v) {
    const n = Number(v);
    if (v === null || v === undefined || v === '' || !Number.isFinite(n)) return;
    const lastX = points.length ? points[points.length - 1].x : cw - STEP;
    points.push({ v: n, x: Math.min(lastX + STEP, cw) });
    if (points.length > 64) points.shift();
    drawFrame();
  }

  function initCanvas() {
    uni
      .createSelectorQuery()
      .in(instance.proxy)
      .select('#' + cid)
      .fields({ node: true, size: true })
      .exec((res) => {
        const info = res && res[0];
        if (disposed || !info || !info.width) return;
        cw = info.width;
        ch = info.height;
        // #ifdef MP-WEIXIN
        if (info.node) {
          const canvas = info.node;
          const dpr =
            (uni.getWindowInfo
              ? uni.getWindowInfo().pixelRatio
              : uni.getSystemInfoSync().pixelRatio) || 2;
          canvas.width = cw * dpr;
          canvas.height = ch * dpr;
          ctx = canvas.getContext('2d');
          ctx.scale(dpr, dpr);
          legacy = false;
          finishInit();
        }
        // #endif
        // #ifndef MP-WEIXIN
        ctx = uni.createCanvasContext(cid, instance.proxy);
        legacy = true;
        finishInit();
        // #endif
      });
  }

  function finishInit() {
    // 初始化前收到的数据按实际画布宽度重新定位。
    points.forEach((p, i) => {
      p.x = cw - (points.length - 1 - i) * STEP;
    });
    canvasReady.value = true;
    drawFrame();
    syncAnimation();
  }

  function syncAnimation() {
    if (!props.animate || !points.length) {
      stop();
    } else if (ctx && !timer) {
      timer = setInterval(tick, TICK);
    }
  }

  function stop() {
    if (timer) {
      clearInterval(timer);
      timer = null;
    }
  }

  watch(
    [() => props.resetKey, () => props.value],
    ([key, value], [oldKey, oldValue] = []) => {
      if (key !== oldKey || value == null || value === '') {
        points = [];
        gridPhase = 0;
        drawFrame();
      }
      if (key !== oldKey || value !== oldValue) pushValue(value);
      syncAnimation();
    },
    { immediate: true },
  );
  watch(() => props.animate, syncAnimation);
  onMounted(() => { initTimer = setTimeout(initCanvas, 50); });
  onUnmounted(() => {
    disposed = true;
    clearTimeout(initTimer);
    stop();
  });
</script>

<style scoped>
  .ecg-wrap {
    width: 100%;
    border-radius: 8px;
    overflow: hidden;
    display: block;
  }
  .ecg-pending {
    background-image: repeating-linear-gradient(90deg, #DCE9DE 0, #DCE9DE 1px, transparent 1px, transparent 16px), linear-gradient(transparent calc(50% - .5px), #DCE9DE calc(50% - .5px), #DCE9DE calc(50% + .5px), transparent calc(50% + .5px));
  }
  .ecg-canvas {
    width: 100%;
    height: 100%;
    display: block;
  }
</style>
