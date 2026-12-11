<script setup>
import { ElMessageBox } from 'element-plus';

defineProps({
  conversations: { type: Array, default: () => [] },
  activeId: { type: Number, default: null },
  keyword: { type: String, default: '' },
  disabled: { type: Boolean, default: false }
});

const emit = defineEmits(['new', 'select', 'update:keyword', 'rename', 'pin', 'delete']);

function onInput(event) {
  emit('update:keyword', event.target.value);
}

function formatTime(value) {
  if (!value) return '';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return '';
  const pad = (num) => String(num).padStart(2, '0');
  return `${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

async function onCommand(command, conversation) {
  if (command === 'rename') {
    let value;
    try {
      ({ value } = await ElMessageBox.prompt('请输入新的会话标题', '修改标题', {
        inputValue: conversation.title,
        inputValidator: (val) => (val && val.trim() ? true : '标题不能为空'),
        confirmButtonText: '保存',
        cancelButtonText: '取消'
      }));
    } catch {
      return;
    }
    emit('rename', { id: conversation.id, title: value.trim() });
  } else if (command === 'pin') {
    emit('pin', { id: conversation.id, pinned: !conversation.pinned });
  } else if (command === 'delete') {
    try {
      await ElMessageBox.confirm('删除后该会话与全部消息不可恢复，确定删除？', '删除会话', {
        type: 'warning',
        confirmButtonText: '删除',
        cancelButtonText: '取消',
        confirmButtonClass: 'conv-confirm-danger'
      });
    } catch {
      return;
    }
    emit('delete', { id: conversation.id });
  }
}
</script>

<template>
  <aside class="sidebar">
    <button class="new-btn" :disabled="disabled" @click="emit('new')">＋ 新建对话</button>
    <input
      class="search"
      :value="keyword"
      placeholder="搜索会话"
      @input="onInput"
    />
    <div class="conv-list">
      <div
        v-for="conversation in conversations"
        :key="conversation.id"
        class="conv-item"
        :class="{ active: conversation.id === activeId }"
        @click="emit('select', conversation.id)"
      >
        <span class="conv-main">
          <span class="conv-title-row">
            <span class="conv-title">{{ conversation.title }}</span>
            <span v-if="conversation.pinned" class="conv-pin">置顶</span>
          </span>
          <span class="conv-time">{{ formatTime(conversation.updatedAt || conversation.createdAt) }}</span>
        </span>
        <span class="conv-actions" @click.stop>
          <el-dropdown
            trigger="click"
            :disabled="disabled"
            popper-class="conv-menu"
            @command="(command) => onCommand(command, conversation)"
          >
            <span class="conv-more" title="会话操作">⋯</span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="rename">修改标题</el-dropdown-item>
                <el-dropdown-item command="pin">{{ conversation.pinned ? '取消置顶' : '置顶' }}</el-dropdown-item>
                <el-dropdown-item command="delete" class="conv-danger" divided>
                  <span class="conv-danger-inner">
                    <svg
                      viewBox="0 0 24 24"
                      width="13"
                      height="13"
                      fill="none"
                      stroke="currentColor"
                      stroke-width="2"
                      stroke-linecap="round"
                      stroke-linejoin="round"
                      aria-hidden="true"
                    >
                      <path d="M3 6h18" />
                      <path d="M8 6V4a1 1 0 0 1 1-1h6a1 1 0 0 1 1 1v2" />
                      <path d="M19 6l-1 14a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2L5 6" />
                      <path d="M10 11v6" />
                      <path d="M14 11v6" />
                    </svg>
                    <span>删除</span>
                  </span>
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </span>
      </div>
      <p v-if="!conversations.length" class="conv-empty">
        {{ keyword ? '没有匹配的会话' : '还没有会话' }}
      </p>
    </div>
  </aside>
</template>
