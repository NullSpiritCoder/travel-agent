<script setup>
import { computed } from 'vue';

const props = defineProps({
  username: { type: String, default: '' }
});

const emit = defineEmits(['logout']);

const initial = computed(() => (props.username || '游').slice(0, 1).toUpperCase());

function onCommand(command) {
  if (command === 'logout') {
    emit('logout');
  }
}
</script>

<template>
  <el-dropdown
    class="user-badge-wrap"
    trigger="click"
    popper-class="user-menu"
    placement="bottom-end"
    @command="onCommand"
  >
    <button class="user-badge" type="button" :title="username">{{ initial }}</button>
    <template #dropdown>
      <el-dropdown-menu>
        <div class="user-menu-header">{{ username }}</div>
        <el-dropdown-item divided command="logout" class="user-logout">退出登录</el-dropdown-item>
      </el-dropdown-menu>
    </template>
  </el-dropdown>
</template>
