<script setup>
import { computed, onMounted, onUnmounted, ref, watch } from 'vue';
import { ElMessage } from 'element-plus';
import ConversationSidebar from './components/ConversationSidebar.vue';
import ChatPanel from './components/ChatPanel.vue';
import WelcomePanel from './components/WelcomePanel.vue';
import LoginDialog from './components/LoginDialog.vue';
import UserBadge from './components/UserBadge.vue';
import {
  clearAuth,
  createConversation,
  deleteConversation,
  fetchMe,
  getToken,
  listConversations,
  listMessages,
  logout as logoutApi,
  streamChat,
  updateConversationPinned,
  updateConversationTitle
} from './api';

const authed = ref(false);
const user = ref(null);
const entered = ref(false);
const loginVisible = ref(false);
const pendingSend = ref(null);

const conversations = ref([]);
const activeId = ref(null);
const messages = ref([]);
const keyword = ref('');
const deepThinking = ref(false);
const streaming = ref(false);

const activeTitle = computed(() => {
  if (activeId.value == null) return '新对话';
  return conversations.value.find((item) => item.id === activeId.value)?.title || '新对话';
});

let searchTimer = null;

async function loadConversations() {
  if (!authed.value) return;
  try {
    conversations.value = await listConversations(keyword.value.trim());
  } catch (error) {
    ElMessage.error(error.message);
  }
}

watch(keyword, () => {
  clearTimeout(searchTimer);
  searchTimer = setTimeout(loadConversations, 300);
});

/**
 * 恢复到未登录的欢迎页，清空会话与登录态。
 */
function resetToWelcome() {
  authed.value = false;
  user.value = null;
  entered.value = false;
  loginVisible.value = false;
  pendingSend.value = null;
  conversations.value = [];
  activeId.value = null;
  messages.value = [];
  keyword.value = '';
  streaming.value = false;
}

/**
 * 启动时校验本地 token：有效则直接进入首页，无效则停留在欢迎页。
 */
async function restoreSession() {
  if (!getToken()) return;
  try {
    const me = await fetchMe();
    authed.value = true;
    user.value = { userId: me.userId, username: me.username };
    entered.value = true;
    await loadConversations();
  } catch (error) {
    if (error.code === 'UNAUTHORIZED') {
      clearAuth();
    }
    resetToWelcome();
  }
}

onMounted(() => {
  window.addEventListener('auth-required', resetToWelcome);
  restoreSession();
});

onUnmounted(() => {
  window.removeEventListener('auth-required', resetToWelcome);
  clearTimeout(searchTimer);
});

/**
 * 登录成功：进入首页并立即加载会话列表；存在待发送消息时随后自动发出。
 */
async function onLoginSuccess(account) {
  authed.value = true;
  user.value = account;
  entered.value = true;
  await loadConversations();
  const pending = pendingSend.value;
  pendingSend.value = null;
  if (pending) {
    send(pending);
  }
}

async function handleLogout() {
  if (streaming.value) return;
  try {
    await logoutApi();
  } catch {
    // 服务端登出失败不阻塞本地退出
  }
  resetToWelcome();
}

function newConversation() {
  if (streaming.value) return;
  activeId.value = null;
  messages.value = [];
}

async function selectConversation(id) {
  if (streaming.value || id === activeId.value) return;
  activeId.value = id;
  messages.value = [];
  try {
    const history = await listMessages(id);
    messages.value = history.map((item) => ({ role: item.role, content: item.content }));
  } catch (error) {
    ElMessage.error(error.message);
  }
}

async function renameConversation({ id, title }) {
  try {
    await updateConversationTitle(id, title);
    await loadConversations();
  } catch (error) {
    ElMessage.error(error.message);
  }
}

async function pinConversation({ id, pinned }) {
  try {
    await updateConversationPinned(id, pinned);
    await loadConversations();
  } catch (error) {
    ElMessage.error(error.message);
  }
}

async function removeConversation({ id }) {
  try {
    await deleteConversation(id);
    if (activeId.value === id) {
      activeId.value = null;
      messages.value = [];
    }
    await loadConversations();
  } catch (error) {
    ElMessage.error(error.message);
  }
}

async function send(content) {
  if (streaming.value || !content) return;
  if (!authed.value) {
    pendingSend.value = content;
    loginVisible.value = true;
    return;
  }
  streaming.value = true;
  let assistantIndex = -1;
  try {
    let conversationId = activeId.value;
    if (conversationId == null || messages.value.length === 0) {
      const conversation = await createConversation(content);
      conversationId = conversation.id;
      activeId.value = conversation.id;
      conversations.value = [conversation, ...conversations.value];
    }
    entered.value = true;

    messages.value.push({ role: 'user', content });
    assistantIndex = messages.value.length;
    messages.value.push({
      role: 'assistant',
      content: '',
      tips: [],
      intent: '',
      elapsedMs: null,
      error: '',
      status: '',
      streaming: true
    });

    await streamChat(
      { conversationId, message: content, deepThinking: deepThinking.value },
      {
        onStatus: (data) => {
          messages.value[assistantIndex].status = data.text || '';
        },
        onMeta: (data) => {
          messages.value[assistantIndex].intent = data.intent || '';
        },
        onTips: (data) => {
          messages.value[assistantIndex].tips = data.tips || [];
        },
        onDelta: (data) => {
          const message = messages.value[assistantIndex];
          message.status = '';
          message.content += data.text || '';
        },
        onDone: (data) => {
          const message = messages.value[assistantIndex];
          message.streaming = false;
          message.elapsedMs = data.elapsedMs ?? null;
          if (data.conversationId) {
            activeId.value = data.conversationId;
          }
        },
        onError: (data) => {
          const message = messages.value[assistantIndex];
          message.streaming = false;
          message.error = data.message || '服务异常，请稍后重试';
        }
      }
    );
    await loadConversations();
  } catch (error) {
    if (assistantIndex >= 0 && messages.value[assistantIndex]) {
      const message = messages.value[assistantIndex];
      message.streaming = false;
      message.error = message.error || error.message;
    } else {
      ElMessage.error(error.message);
    }
  } finally {
    streaming.value = false;
    if (assistantIndex >= 0 && messages.value[assistantIndex]) {
      messages.value[assistantIndex].streaming = false;
    }
  }
}
</script>

<template>
  <div class="app-root">
    <div v-if="entered" class="layout">
      <ConversationSidebar
        v-model:keyword="keyword"
        :conversations="conversations"
        :active-id="activeId"
        :disabled="streaming"
        @new="newConversation"
        @select="selectConversation"
        @rename="renameConversation"
        @pin="pinConversation"
        @delete="removeConversation"
      />
      <ChatPanel
        v-model:deep-thinking="deepThinking"
        :messages="messages"
        :streaming="streaming"
        :title="activeTitle"
        :active-id="activeId"
        @send="send"
      />
    </div>
    <WelcomePanel v-else v-model:deep-thinking="deepThinking" :streaming="streaming" @send="send" />
    <button v-if="!authed" class="login-entry" type="button" @click="loginVisible = true">登录</button>
    <UserBadge v-if="authed && user" :username="user.username" @logout="handleLogout" />
    <LoginDialog v-model:visible="loginVisible" @success="onLoginSuccess" />
  </div>
</template>
