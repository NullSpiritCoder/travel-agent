<script setup>
import { computed } from 'vue';
import MarkdownIt from 'markdown-it';

const props = defineProps({
  message: { type: Object, required: true }
});

const INTENT_LABELS = {
  plan: '旅行规划',
  weather: '天气查询',
  attraction: '景点推荐',
  chat: '对话'
};

const md = new MarkdownIt({ html: false, linkify: true, breaks: true });
const defaultLinkOpen = md.renderer.rules.link_open
  || ((tokens, index, options, env, self) => self.renderToken(tokens, index, options));
md.renderer.rules.link_open = (tokens, index, options, env, self) => {
  tokens[index].attrSet('target', '_blank');
  tokens[index].attrSet('rel', 'noopener noreferrer');
  return defaultLinkOpen(tokens, index, options, env, self);
};

const isUser = computed(() => props.message.role === 'user');
const html = computed(() => md.render(props.message.content || ''));
const tips = computed(() => props.message.tips || []);
const label = computed(() => (
  props.message.intent ? INTENT_LABELS[props.message.intent] || props.message.intent : '旅行规划'
));
const elapsed = computed(() => (
  props.message.elapsedMs != null ? `${(props.message.elapsedMs / 1000).toFixed(1)}s` : ''
));
const showMeta = computed(() => Boolean(
  props.message.intent || props.message.streaming || elapsed.value || props.message.error
));
</script>

<template>
  <div class="row" :class="isUser ? 'row-user' : 'row-assistant'">
    <div v-if="isUser" class="bubble-user">{{ message.content }}</div>
    <div v-else class="assistant-block">
      <div v-if="showMeta" class="assistant-meta">
        <span class="dot" :class="{ error: Boolean(message.error) }"></span>
        <span>{{ label }}</span>
        <span v-if="message.streaming">{{ message.status || '生成中…' }}</span>
        <span v-else-if="elapsed">{{ elapsed }}</span>
        <span v-if="message.error" class="meta-error">{{ message.error }}</span>
      </div>
      <div v-if="tips.length" class="tips">
        <div class="tips-title">出行清单 · {{ tips.length }} 项</div>
        <div class="tips-chips">
          <span v-for="(tip, index) in tips" :key="index" class="chip">{{ tip }}</span>
        </div>
      </div>
      <div v-if="message.content" class="markdown" v-html="html"></div>
      <div v-if="message.streaming && !message.content" class="typing">
        <span></span><span></span><span></span>
      </div>
    </div>
  </div>
</template>
