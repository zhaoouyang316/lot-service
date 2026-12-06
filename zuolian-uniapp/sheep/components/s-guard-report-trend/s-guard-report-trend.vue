<template>
  <view class="trend">
    <!-- #ifdef MP-WEIXIN -->
    <canvas :id="canvasId" type="2d" class="trend-canvas" />
    <!-- #endif -->
    <!-- #ifndef MP-WEIXIN -->
    <canvas :id="canvasId" :canvas-id="canvasId" class="trend-canvas" />
    <!-- #endif -->
    <text class="trend-axis-label">检测经过时间（秒）</text>
  </view>
</template>

<script setup>
  import { getCurrentInstance, onMounted, watch } from 'vue';

  const props = defineProps({
    samples: { type: Array, required: true },
    color: { type: String, default: '#246A54' },
  });
  const instance = getCurrentInstance().proxy;
  const canvasId = 'reportTrend' + Math.random().toString(36).slice(2, 10);
  let context;
  let width;
  let height;

  function draw() {
    if (!context) return;
    const ctx = context;
    ctx.clearRect(0, 0, width, height);
    let low = Infinity;
    let high = -Infinity;
    for (const sample of props.samples) {
      if (!Number.isFinite(sample)) continue;
      low = Math.min(low, sample);
      high = Math.max(high, sample);
    }
    if (!Number.isFinite(low)) return;
    const padding = Math.max(1, (high - low) * 0.08);
    low = Math.max(0, Math.floor(low - padding));
    high = Math.ceil(high + padding);

    const left = 38;
    const right = width - 16;
    const top = 10;
    const bottom = height - 23;
    const lastIndex = Math.max(1, props.samples.length - 1);
    const x = (index) => left + ((right - left) * index) / lastIndex;
    const y = (value) => bottom - ((bottom - top) * (value - low)) / (high - low);

    ctx.lineWidth = 1;
    ctx.strokeStyle = '#DEE8DE';
    ctx.fillStyle = '#52695D';
    if (ctx.setFontSize) ctx.setFontSize(11);
    else ctx.font = '11px sans-serif';
    ctx.textAlign = 'right';
    ctx.textBaseline = 'middle';
    for (const level of new Set([high, Math.round((high + low) / 2), low])) {
      ctx.beginPath();
      ctx.moveTo(left, y(level));
      ctx.lineTo(right, y(level));
      ctx.stroke();
      ctx.fillText(String(level), left - 7, y(level));
    }
    ctx.textBaseline = 'top';
    ctx.textAlign = 'left';
    ctx.fillText('0', left, bottom + 5);
    ctx.textAlign = 'right';
    if (props.samples.length > 1) ctx.fillText(String(lastIndex), right, bottom + 5);

    ctx.strokeStyle = props.color;
    ctx.fillStyle = props.color;
    ctx.lineWidth = 1.7;
    ctx.beginPath();
    props.samples.forEach((sample, index) => {
      if (!Number.isFinite(sample)) return;
      if (Number.isFinite(props.samples[index - 1])) ctx.lineTo(x(index), y(sample));
      else ctx.moveTo(x(index), y(sample));
    });
    ctx.stroke();
    props.samples.forEach((sample, index) => {
      if (!Number.isFinite(sample) || Number.isFinite(props.samples[index - 1]) ||
          Number.isFinite(props.samples[index + 1])) return;
      ctx.beginPath();
      ctx.arc(x(index), y(sample), 2, 0, Math.PI * 2);
      ctx.fill();
    });
    // #ifndef MP-WEIXIN
    ctx.draw();
    // #endif
  }

  onMounted(() => {
    const query = uni.createSelectorQuery().in(instance);
    const selector = query.select('#' + canvasId);
    // #ifdef MP-WEIXIN
    selector.fields({ node: true, size: true });
    // #endif
    // #ifndef MP-WEIXIN
    selector.boundingClientRect();
    // #endif
    query.exec(([info]) => {
      if (!info?.width || !info.height) return;
      width = info.width;
      height = info.height;
      // #ifdef MP-WEIXIN
      if (!info.node) return;
      const pixelRatio = (uni.getWindowInfo ? uni.getWindowInfo() : uni.getSystemInfoSync()).pixelRatio || 1;
      info.node.width = Math.round(width * pixelRatio);
      info.node.height = Math.round(height * pixelRatio);
      context = info.node.getContext('2d');
      context.scale(pixelRatio, pixelRatio);
      // #endif
      // #ifndef MP-WEIXIN
      context = uni.createCanvasContext(canvasId, instance);
      // #endif
      draw();
    });
  });
  watch(() => props.samples, draw);
</script>

<style scoped>
  .trend { padding: 3px 12px 12px; }
  .trend-canvas { display: block; width: 100%; height: 154px; }
  .trend-axis-label { display: block; color: #52695D; font-size: 12px; text-align: center; }
</style>
