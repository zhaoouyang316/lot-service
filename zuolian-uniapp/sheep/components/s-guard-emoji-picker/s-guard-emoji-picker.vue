<template>
  <view class="guard-emoji-grid">
    <button v-for="item in quickEmojis" :key="item.symbol" class="ss-reset-button guard-emoji-item"
      hover-class="guard-emoji-pressed" :aria-label="item.label" @tap="emit('select', item.symbol)">
      <text>{{ item.symbol }}</text>
    </button>
  </view>
</template>

<script setup>
  const emit = defineEmits(['select']);
  const quickEmojis = [
    { symbol: '😊', label: '微笑' }, { symbol: '😄', label: '开心' },
    { symbol: '😂', label: '笑哭' }, { symbol: '🥰', label: '喜欢' },
    { symbol: '😘', label: '飞吻' }, { symbol: '🤗', label: '抱抱' },
    { symbol: '❤️', label: '爱心' }, { symbol: '👍', label: '点赞' },
    { symbol: '👏', label: '鼓掌' }, { symbol: '👋', label: '打招呼' },
    { symbol: '👌', label: '收到' }, { symbol: '💪', label: '加油' },
    { symbol: '🙏', label: '感谢' }, { symbol: '🌷', label: '鲜花' },
    { symbol: '🎉', label: '庆祝' }, { symbol: '🎂', label: '生日' },
    { symbol: '☀️', label: '早安' }, { symbol: '🌙', label: '晚安' },
    { symbol: '😋', label: '好吃' }, { symbol: '🍚', label: '吃饭' },
    { symbol: '☕', label: '喝茶' }, { symbol: '😴', label: '困了' },
    { symbol: '🥺', label: '可怜' }, { symbol: '😢', label: '难过' },
  ];
</script>

<style scoped>
  .guard-emoji-grid { display: flex; flex-wrap: wrap; width: 100%; }
  .guard-emoji-grid .guard-emoji-item { flex: 0 0 16.666%; height: 44px; font-size: 26px; border-radius: 10px; line-height: 1; }
  .guard-emoji-grid .guard-emoji-pressed { background: #E8F1E9; }
</style>
