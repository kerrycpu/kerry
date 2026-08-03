/**
 * 本地会话 store 断言（纯 Node，无 tsx/vitest）。
 *
 * 纯状态变换逻辑从 `src/chatHistory.ts` 内联复制仅用于校验；
 * **以 `desktop-app/src/chatHistory.ts` 为唯一源 of truth**，改逻辑时请同步本文件。
 */

const DEFAULT_TITLE = '新聊天';

function titleFromFirstUserText(text) {
  const t = text.trim().replace(/\s+/g, ' ');
  if (!t) return DEFAULT_TITLE;
  return t.length > 24 ? `${t.slice(0, 24)}…` : t;
}

function makeEmptySession(id) {
  return {
    id: id ?? `session-${Math.random().toString(36).slice(2)}`,
    title: DEFAULT_TITLE,
    updatedAt: Date.now(),
    messages: [],
  };
}

function createSession(state) {
  const session = makeEmptySession();
  return {
    state: {
      sessions: [session, ...state.sessions],
      activeSessionId: session.id,
    },
    sessionId: session.id,
  };
}

function setActiveSession(state, id) {
  if (!state.sessions.some((s) => s.id === id)) return state;
  return { ...state, activeSessionId: id };
}

function upsertMessages(state, sessionId, messages, titleHint) {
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

function assert(cond, msg) {
  if (!cond) {
    console.error('FAIL:', msg);
    process.exit(1);
  }
}

// 1. 空标题 →「新聊天」
assert(titleFromFirstUserText('') === '新聊天', 'empty string → 新聊天');
assert(titleFromFirstUserText('   \n\t  ') === '新聊天', 'whitespace only → 新聊天');

// 2. 超长截断（24 字 + …）
const long = '这是一段超过二十四个汉字的用户输入用来测试标题截断行为';
const truncated = titleFromFirstUserText(long);
assert(truncated.endsWith('…'), 'long text should end with ellipsis');
assert(truncated.length === 25, `truncated length expected 25, got ${truncated.length}`);
assert(truncated.slice(0, 24) === long.slice(0, 24), 'truncated prefix should match first 24 chars');

const exact24 = '一二三四五六七八九零一二三四五六七八';
assert(titleFromFirstUserText(exact24) === exact24, 'exactly 24 chars should not truncate');

// 空白折叠
assert(titleFromFirstUserText('  hello   world  ') === 'hello world', 'collapse whitespace');

// 3. createSession 后 activeSessionId 指向新 id
const baseSession = makeEmptySession('base-1');
const baseState = { sessions: [baseSession], activeSessionId: 'base-1' };
const { state: afterCreate, sessionId: newId } = createSession(baseState);
assert(newId !== 'base-1', 'new session id should differ from existing');
assert(afterCreate.activeSessionId === newId, 'activeSessionId should point to new session');
assert(afterCreate.sessions.length === 2, 'sessions length should be 2');
assert(afterCreate.sessions[0].id === newId, 'new session should be first in list');

// 4. upsertMessages 更新 updatedAt 与标题
const sid = 'sess-upsert';
const oldUpdatedAt = 1_000;
const seed = {
  sessions: [{
    id: sid,
    title: DEFAULT_TITLE,
    updatedAt: oldUpdatedAt,
    messages: [],
  }],
  activeSessionId: sid,
};
const msgs = [{
  id: 'm1',
  role: 'user',
  kind: 'text',
  content: '你好',
}];
const updated = upsertMessages(seed, sid, msgs, '北京今天天气怎么样');
const target = updated.sessions.find((s) => s.id === sid);
assert(target.updatedAt >= oldUpdatedAt, 'updatedAt should advance');
assert(target.messages.length === 1, 'messages should be written');
assert(target.title === '北京今天天气怎么样', 'title should update from titleHint');

// 已有自定义标题时不被 titleHint 覆盖
const titled = {
  sessions: [{
    id: sid,
    title: '已有标题',
    updatedAt: oldUpdatedAt,
    messages: [],
  }],
  activeSessionId: sid,
};
const kept = upsertMessages(titled, sid, msgs, '不应覆盖');
assert(kept.sessions[0].title === '已有标题', 'custom title should be preserved');

// setActiveSession
const multi = {
  sessions: [makeEmptySession('a'), makeEmptySession('b')],
  activeSessionId: 'a',
};
const switched = setActiveSession(multi, 'b');
assert(switched.activeSessionId === 'b', 'setActiveSession should switch active id');
assert(setActiveSession(multi, 'missing').activeSessionId === 'a', 'unknown id should noop');

// upsertMessages unknown id → same reference
const noopUpsert = upsertMessages(seed, 'missing-session', msgs, 'ignored');
assert(noopUpsert === seed, 'upsertMessages unknown id should return same state reference');

console.log('chat-history ok');
process.exit(0);
