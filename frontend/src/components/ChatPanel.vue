<script setup>
import { computed, nextTick, ref, watch } from 'vue';
import MessageBubble from './MessageBubble.vue';

const props = defineProps({
  messages: { type: Array, default: () => [] },
  streaming: { type: Boolean, default: false },
  deepThinking: { type: Boolean, default: false },
  title: { type: String, default: '新对话' },
  activeId: { type: Number, default: null }
});

const emit = defineEmits(['send', 'update:deepThinking']);

const draft = ref('');
const scroller = ref(null);
let stickToBottom = true;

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

function onScroll() {
  const element = scroller.value;
  if (!element) return;
  stickToBottom = element.scrollHeight - element.scrollTop - element.clientHeight < 80;
}

function scrollToBottom() {
  nextTick(() => {
    const element = scroller.value;
    if (element) element.scrollTop = element.scrollHeight;
  });
}

watch(
  () => props.messages,
  () => {
    if (stickToBottom) scrollToBottom();
  },
  { deep: true }
);

watch(
  () => props.activeId,
  () => {
    stickToBottom = true;
    scrollToBottom();
  }
);
</script>

<template>
  <section class="chat">
    <header class="chat-header">
      <span class="chat-title">{{ title }}</span>
      <span v-if="activeId != null" class="chat-id">conversationId {{ activeId }}</span>
    </header>

    <div ref="scroller" class="messages" @scroll="onScroll">
      <div v-if="!messages.length" class="empty">
        <p class="empty-title">今天想去哪？</p>
        <p class="empty-hint">输入城市和天数，例如「北京 3 天，第 2 天小雨」，我会给出每日路线与出行清单。</p>
      </div>
      <MessageBubble v-for="(message, index) in messages" :key="index" :message="message" />
    </div>

    <footer class="composer">
      <div class="composer-inner">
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
    </footer>
  </section>
</template>
