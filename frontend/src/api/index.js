import axios from 'axios';

const API_BASE = (import.meta.env.VITE_API_BASE || 'http://localhost:8080').replace(/\/$/, '');
const TOKEN_KEY = 'travel.token';
const USER_KEY = 'travel.user';

const http = axios.create({ baseURL: API_BASE, timeout: 15000 });

/**
 * 读取本地 token。
 */
export function getToken() {
  return localStorage.getItem(TOKEN_KEY);
}

/**
 * 读取本地缓存的登录用户信息（{ userId, username }）。
 */
export function getUser() {
  try {
    return JSON.parse(localStorage.getItem(USER_KEY)) || null;
  } catch {
    return null;
  }
}

/**
 * 登录成功后持久化 token 与用户信息。
 */
export function saveAuth(token, user) {
  localStorage.setItem(TOKEN_KEY, token);
  localStorage.setItem(USER_KEY, JSON.stringify(user));
}

/**
 * 清除本地登录态。
 */
export function clearAuth() {
  localStorage.removeItem(TOKEN_KEY);
  localStorage.removeItem(USER_KEY);
}

/**
 * 401 统一处理：清除登录态并广播 auth-required 事件，由根组件切回欢迎页。
 */
function notifyAuthRequired() {
  clearAuth();
  window.dispatchEvent(new CustomEvent('auth-required'));
}

http.interceptors.request.use((config) => {
  const token = getToken();
  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

http.interceptors.response.use(
  (response) => {
    const body = response.data;
    if (body && body.code === 'OK') {
      return body.result;
    }
    const error = new Error(body?.message || '请求失败');
    error.code = body?.code;
    return Promise.reject(error);
  },
  (error) => {
    const body = error.response?.data;
    const wrapped = new Error(
      body?.message || (error.code === 'ECONNABORTED' ? '请求超时' : '网络异常，请确认后端已启动')
    );
    wrapped.code = body?.code || error.code;
    if (error.response?.status === 401) {
      notifyAuthRequired();
    }
    return Promise.reject(wrapped);
  }
);

/**
 * 登录（用户名首次登录自动注册）。
 */
export function login(username, password) {
  return http.post('/api/auth/login', { username, password });
}

/**
 * 退出登录，使服务端 token 失效。
 */
export function logout() {
  return http.post('/api/auth/logout');
}

/**
 * 校验当前 token 并获取登录用户信息。
 */
export function fetchMe() {
  return http.get('/api/auth/me');
}

/**
 * 会话列表 / 标题搜索。
 */
export function listConversations(keyword) {
  return http.get('/api/conversations', { params: keyword ? { keyword } : {} });
}

/**
 * 新建会话，标题由首条消息截断生成。
 */
export function createConversation(firstMessage) {
  return http.post('/api/conversations', { firstMessage });
}

/**
 * 会话历史消息。
 */
export function listMessages(conversationId) {
  return http.get(`/api/conversations/${conversationId}/messages`);
}

/**
 * 修改会话标题。
 */
export function updateConversationTitle(conversationId, title) {
  return http.put(`/api/conversations/${conversationId}/title`, { title });
}

/**
 * 会话置顶 / 取消置顶。
 */
export function updateConversationPinned(conversationId, pinned) {
  return http.put(`/api/conversations/${conversationId}/pinned`, { pinned });
}

/**
 * 删除会话及其全部消息。
 */
export function deleteConversation(conversationId) {
  return http.delete(`/api/conversations/${conversationId}`);
}

/**
 * SSE 流式聊天：POST /api/chat，按事件分发 status / meta / tips / delta / done / error。
 */
export async function streamChat(payload, handlers) {
  const headers = { 'Content-Type': 'application/json', Accept: 'text/event-stream' };
  const token = getToken();
  if (token) {
    headers.Authorization = `Bearer ${token}`;
  }

  const response = await fetch(`${API_BASE}/api/chat`, {
    method: 'POST',
    headers,
    body: JSON.stringify({ ...payload, stream: true })
  });

  if (!response.ok) {
    if (response.status === 401) {
      notifyAuthRequired();
    }
    let message = `请求失败（HTTP ${response.status}）`;
    try {
      const body = await response.json();
      if (body?.message) message = body.message;
    } catch {
      // 响应体非 JSON 时使用默认文案
    }
    throw new Error(message);
  }
  if (!response.body) {
    throw new Error('当前浏览器不支持流式响应');
  }

  const reader = response.body.getReader();
  const decoder = new TextDecoder('utf-8');
  const dispatchMap = {
    status: handlers.onStatus,
    meta: handlers.onMeta,
    tips: handlers.onTips,
    delta: handlers.onDelta,
    done: handlers.onDone,
    error: handlers.onError
  };

  let buffer = '';
  let finished = false;

  const dispatch = (rawEvent) => {
    let event = 'message';
    const dataLines = [];
    rawEvent.split(/\r?\n/).forEach((line) => {
      if (line.startsWith('event:')) {
        event = line.slice(6).trim();
      } else if (line.startsWith('data:')) {
        dataLines.push(line.slice(5).trimStart());
      }
    });
    if (!dataLines.length) return;
    let data;
    try {
      data = JSON.parse(dataLines.join('\n'));
    } catch {
      return;
    }
    if (event === 'done' || event === 'error') {
      finished = true;
    }
    dispatchMap[event]?.(data);
  };

  while (true) {
    const { value, done } = await reader.read();
    if (done) break;
    buffer += decoder.decode(value, { stream: true });
    let index;
    while ((index = buffer.indexOf('\n\n')) >= 0) {
      const rawEvent = buffer.slice(0, index);
      buffer = buffer.slice(index + 2);
      dispatch(rawEvent);
    }
  }

  if (!finished) {
    throw new Error('连接意外中断，请重试');
  }
}
