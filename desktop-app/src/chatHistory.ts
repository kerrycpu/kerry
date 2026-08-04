import type { ChatHistoryState, ChatMessage, ChatSession } from './chatTypes';

export const HISTORY_KEY = 'desktop-agent-chat-history-v1';
export const OLD_SESSION_KEY = 'desktop-agent-session-id';
/** 跨窗口请求主壳聚焦到指定会话（ball/chat → home） */
export const FOCUS_SESSION_KEY = 'desktop-agent-focus-session';

const DEFAULT_TITLE = '新聊天';

/**
 * 从首条用户文本生成会话标题（约 24 字截断）。
 *
 * @param text 用户输入原文
 * @return 截断后的标题；空文本时返回「新聊天」
 */
export function titleFromFirstUserText(text: string): string {
  const t = text.trim().replace(/\s+/g, ' ');
  if (!t) return DEFAULT_TITLE;
  return t.length > 24 ? `${t.slice(0, 24)}…` : t;
}

function newSessionId(): string {
  return crypto.randomUUID();
}

function makeEmptySession(id?: string): ChatSession {
  return {
    id: id ?? newSessionId(),
    title: DEFAULT_TITLE,
    updatedAt: Date.now(),
    messages: [],
  };
}

function readHistoryRaw(): string | null {
  try {
    return localStorage.getItem(HISTORY_KEY);
  } catch {
    return null;
  }
}

function readOldSessionId(): string | null {
  try {
    return localStorage.getItem(OLD_SESSION_KEY);
  } catch {
    return null;
  }
}

function writeHistoryRaw(json: string): void {
  try {
    localStorage.setItem(HISTORY_KEY, json);
  } catch {
    // quota / private mode — caller仍持有内存态
  }
}

function isChatMessage(value: unknown): value is ChatMessage {
  if (!value || typeof value !== 'object') return false;
  const m = value as ChatMessage;
  return (
    typeof m.id === 'string'
    && (m.role === 'user' || m.role === 'assistant')
    && typeof m.kind === 'string'
    && typeof m.content === 'string'
  );
}

function isChatSession(value: unknown): value is ChatSession {
  if (!value || typeof value !== 'object') return false;
  const s = value as ChatSession;
  return (
    typeof s.id === 'string'
    && typeof s.title === 'string'
    && typeof s.updatedAt === 'number'
    && Array.isArray(s.messages)
    && s.messages.every(isChatMessage)
  );
}

function parseHistoryState(raw: string): ChatHistoryState | null {
  try {
    const parsed: unknown = JSON.parse(raw);
    if (!parsed || typeof parsed !== 'object') return null;
    const candidate = parsed as ChatHistoryState;
    if (
      !Array.isArray(candidate.sessions)
      || candidate.sessions.length === 0
      || typeof candidate.activeSessionId !== 'string'
      || !candidate.sessions.every(isChatSession)
    ) {
      return null;
    }
    if (!candidate.sessions.some((s) => s.id === candidate.activeSessionId)) {
      return {
        ...candidate,
        activeSessionId: candidate.sessions[0].id,
      };
    }
    return candidate;
  } catch {
    return null;
  }
}

function migrateFromOldSessionKey(): ChatHistoryState | null {
  const oldId = readOldSessionId();
  if (!oldId) return null;
  const session = makeEmptySession(oldId);
  return {
    sessions: [session],
    activeSessionId: session.id,
  };
}

function createInitialState(): ChatHistoryState {
  const session = makeEmptySession();
  return {
    sessions: [session],
    activeSessionId: session.id,
  };
}

/**
 * 从 localStorage 加载会话历史；无数据时新建空会话，存在旧 session key 时迁移。
 *
 * @return 当前历史状态（含至少一个会话）
 */
export function loadHistory(): ChatHistoryState {
  const raw = readHistoryRaw();
  if (raw) {
    const parsed = parseHistoryState(raw);
    if (parsed) return parsed;
  }

  const migrated = migrateFromOldSessionKey();
  const state = migrated ?? createInitialState();
  saveHistory(state);
  return state;
}

/**
 * 将会话历史持久化到 localStorage。
 *
 * @param state 待保存的历史状态
 */
export function saveHistory(state: ChatHistoryState): void {
  writeHistoryRaw(JSON.stringify(state));
}

/**
 * 新建空会话并设为当前活跃会话。
 *
 * @param state 当前历史状态
 * @return 更新后的状态与新会话 id
 */
export function createSession(state: ChatHistoryState): { state: ChatHistoryState; sessionId: string } {
  const session = makeEmptySession();
  return {
    state: {
      sessions: [session, ...state.sessions],
      activeSessionId: session.id,
    },
    sessionId: session.id,
  };
}

/**
 * 切换当前活跃会话。
 *
 * @param state 当前历史状态
 * @param id 目标会话 id
 * @return 更新后的状态；id 不存在时原样返回
 */
export function setActiveSession(state: ChatHistoryState, id: string): ChatHistoryState {
  if (!state.sessions.some((s) => s.id === id)) return state;
  return { ...state, activeSessionId: id };
}

/**
 * 写入指定会话的消息列表，刷新 updatedAt；标题仍为「新聊天」且提供 titleHint 时更新标题。
 *
 * @param state 当前历史状态
 * @param sessionId 目标会话 id
 * @param messages 完整消息列表
 * @param titleHint 可选，用于生成首条标题的用户文本
 * @return 更新后的状态
 */
/**
 * 删除指定会话。若删除的是当前活跃会话，自动切换到最近的其他会话。
 * 若删除后无剩余会话，自动新建一个空会话。
 *
 * @param state 当前历史状态
 * @param sessionId 待删除的会话 id
 * @return 更新后的状态
 */
export function deleteSession(state: ChatHistoryState, sessionId: string): ChatHistoryState {
  const remaining = state.sessions.filter((s) => s.id !== sessionId);
  if (remaining.length === 0) {
    return createInitialState();
  }
  let activeSessionId = state.activeSessionId;
  if (activeSessionId === sessionId) {
    activeSessionId = remaining[0].id;
  }
  return { sessions: remaining, activeSessionId };
}

export function upsertMessages(
  state: ChatHistoryState,
  sessionId: string,
  messages: ChatMessage[],
  titleHint?: string,
): ChatHistoryState {
  if (!state.sessions.some((s) => s.id === sessionId)) return state;
  const now = Date.now();
  const sessions = state.sessions.map((session) => {
    if (session.id !== sessionId) return session;
    let title = session.title;
    if (title === DEFAULT_TITLE && titleHint) {
      title = titleFromFirstUserText(titleHint);
    }
    return {
      ...session,
      messages,
      updatedAt: now,
      title,
    };
  });
  return { ...state, sessions };
}
