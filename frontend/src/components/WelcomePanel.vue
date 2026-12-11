<script setup>
import { computed, ref } from 'vue';

const props = defineProps({
  deepThinking: { type: Boolean, default: false },
  streaming: { type: Boolean, default: false }
});

const emit = defineEmits(['send', 'update:deepThinking']);

const draft = ref('');

const deep = computed({
  get: () => props.deepThinking,
  set: (value) => emit('update:deepThinking', value)
});

function submit() {
  const content = draft.value.trim();
  if (!content || props.streaming) return;
  emit('send', content);
  draft.value = '';
}

function onKeydown(event) {
  if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
    event.preventDefault();
    submit();
  }
}
</script>

<template>
  <div class="welcome">
    <div class="welcome-center">
      <h1 class="welcome-title">今天想去哪？</h1>
      <p class="welcome-hint">输入城市和天数，例如「北京 3 天，第 2 天小雨」，我会给出每日路线与出行清单。</p>
      <div class="composer-inner welcome-composer">
        <el-input
          v-model="draft"
          type="textarea"
          resize="none"
          :autosize="{ minRows: 1, maxRows: 6 }"
          placeholder="输入城市和天数，例如：北京 3 天，第 2 天小雨"
          @keydown="onKeydown"
        />
        <div class="composer-foot">
          <span class="composer-hint">Enter 发送 · Shift+Enter 换行</span>
          <div class="composer-actions">
            <span class="thinking-label">深度思考</span>
            <el-switch v-model="deep" size="small" :disabled="streaming" />
            <button class="send-btn" :disabled="streaming || !draft.trim()" @click="submit">发送</button>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>
