<script setup>
import { ref, watch } from 'vue';
import { login, saveAuth } from '../api';

const props = defineProps({
  visible: { type: Boolean, default: false }
});

const emit = defineEmits(['update:visible', 'success']);

const username = ref('');
const password = ref('');
const submitting = ref(false);
const error = ref('');

watch(
  () => props.visible,
  (visible) => {
    if (visible) {
      error.value = '';
      password.value = '';
    }
  }
);

function close() {
  emit('update:visible', false);
}

async function submit() {
  const name = username.value.trim();
  if (submitting.value) return;
  if (!name || !password.value) {
    error.value = '请输入用户名和密码';
    return;
  }
  submitting.value = true;
  error.value = '';
  try {
    const result = await login(name, password.value);
    const user = { userId: result.userId, username: result.username };
    saveAuth(result.token, user);
    password.value = '';
    error.value = '';
    close();
    emit('success', user);
  } catch (e) {
    error.value = e.message;
  } finally {
    submitting.value = false;
  }
}
</script>

<template>
  <el-dialog
    :model-value="visible"
    title="登录"
    width="380"
    align-center
    class="login-dialog"
    :close-on-click-modal="false"
    @update:model-value="(value) => emit('update:visible', value)"
  >
    <div @keydown.enter.prevent="submit">
      <p class="login-hint">首次登录将自动创建账号</p>
      <el-input
        v-model="username"
        class="login-field"
        placeholder="用户名"
        maxlength="50"
        autocomplete="username"
      />
      <el-input
        v-model="password"
        class="login-field"
        type="password"
        placeholder="密码（至少 6 位）"
        show-password
        maxlength="64"
        autocomplete="current-password"
      />
      <p v-if="error" class="login-error">{{ error }}</p>
      <button class="send-btn login-submit" :disabled="submitting || !username.trim() || !password" @click="submit">
        {{ submitting ? '登录中…' : '登录' }}
      </button>
    </div>
  </el-dialog>
</template>
