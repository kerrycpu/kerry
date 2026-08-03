import { useEffect, useMemo, useState } from 'react';
import App from './App';
import BindGate from './BindGate';
import ProfilePane from './ProfilePane';
import avatarBot from './assets/avatar-bot.png';
import avatarUser from './assets/avatar-user.png';
import {
  FOCUS_SESSION_KEY,
  createSession,
  loadHistory,
  saveHistory,
  setActiveSession,
} from './chatHistory';
import type { ChatHistoryState } from './chatTypes';
import { TOKEN_KEY, authHeaders, clearToken, loadToken } from './desktopAuth';
import { clearProfileCache, type ProfileSnapshot } from './desktopProfile';
import { useDesktopProfile } from './useDesktopProfile';

/**
 * 消费待聚焦会话：URL ?session=（仅首次）或 localStorage focus key。
 *
 * @param fromUrl 是否同时读取 URL ?session=
 * @return 是否发生了切换
 */
function applyPendingFocus(fromUrl = false): boolean {
  const params = fromUrl
    ? new URLSearchParams(window.location.search).get('session')
    : null;
  let focus: string | null = params;
  if (!focus) {
    try {
      focus = localStorage.getItem(FOCUS_SESSION_KEY);
    } catch {
      focus = null;
    }
  }
  if (!focus) return false;

  const next = setActiveSession(loadHistory(), focus);
  saveHistory(next);
  try {
    localStorage.removeItem(FOCUS_SESSION_KEY);
  } catch {
    // ignore
  }
  window.dispatchEvent(new Event('desktop-history-changed'));
  return true;
}

/**
 * 主应用壳：未绑定时全页 BindGate；绑定后左侧会话列表 + 右侧聊天或个人资料。
 */
export default function HomeShell() {
  const [bound, setBound] = useState(() => !!loadToken());
  const [history, setHistory] = useState<ChatHistoryState>(loadHistory);
  const [loggingOut, setLoggingOut] = useState(false);
  const [mainView, setMainView] = useState<'chat' | 'profile'>('chat');

  const apiBase = useMemo(
    () =>
      import.meta.env.VITE_API_BASE_URL ||
      (typeof window !== 'undefined' && '__TAURI_INTERNALS__' in window
        ? 'http://127.0.0.1:8080'
        : ''),
    [],
  );

  const { profile, avatarUrl, refresh } = useDesktopProfile(apiBase);

  function handleBound() {
    setBound(true);
    void refresh();
  }

  async function handleLogout() {
    if (loggingOut) return;
    setLoggingOut(true);
    const token = loadToken();
    try {
      if (token) {
        await fetch(`${apiBase}/api/desktop/bind/logout`, {
          method: 'POST',
          headers: authHeaders(),
        });
      }
    } catch {
      // 本地仍清除，避免卡在已失效会话
    } finally {
      clearToken();
      clearProfileCache();
      setMainView('chat');
      setBound(false);
      setLoggingOut(false);
    }
  }

  function handleProfileSaved(_snapshot: ProfileSnapshot) {
    void refresh();
  }

  useEffect(() => {
    const onStorage = (e: StorageEvent) => {
      if (e.key !== TOKEN_KEY) return;
      if (e.newValue) {
        setBound(true);
        void refresh();
      } else {
        setBound(false);
        setMainView('chat');
      }
    };
    window.addEventListener('storage', onStorage);
    return () => window.removeEventListener('storage', onStorage);
  }, [refresh]);

  useEffect(() => {
    const refreshHistory = () => setHistory(loadHistory());

    const consumeFocus = (fromUrl = false) => {
      if (applyPendingFocus(fromUrl)) {
        refreshHistory();
      }
    };

    const onStorage = () => {
      consumeFocus(false);
      refreshHistory();
    };

    const onVisibility = () => {
      if (document.visibilityState === 'visible') {
        consumeFocus(false);
      }
    };

    window.addEventListener('storage', onStorage);
    window.addEventListener('desktop-history-changed', refreshHistory);
    document.addEventListener('visibilitychange', onVisibility);

    consumeFocus(true);

    return () => {
      window.removeEventListener('storage', onStorage);
      window.removeEventListener('desktop-history-changed', refreshHistory);
      document.removeEventListener('visibilitychange', onVisibility);
    };
  }, []);

  function onNewChat() {
    const { state } = createSession(loadHistory());
    saveHistory(state);
    setHistory(state);
    setMainView('chat');
    window.dispatchEvent(new Event('desktop-history-changed'));
  }

  function onSelect(id: string) {
    const state = setActiveSession(loadHistory(), id);
    saveHistory(state);
    setHistory(state);
    setMainView('chat');
    window.dispatchEvent(new Event('desktop-history-changed'));
  }

  if (!bound) {
    return <BindGate apiBase={apiBase} onBound={handleBound} />;
  }

  const sessions = [...history.sessions].sort((a, b) => b.updatedAt - a.updatedAt);
  const displayName = profile?.displayName || '已绑定用户';
  const sidebarAvatar = avatarUrl || avatarUser;

  return (
    <div className="home-shell">
      <aside className="home-sidebar">
        <div className="home-sidebar-top">
          <div className="home-brand">
            <img src={avatarBot} alt="" />
            <span>Kora</span>
          </div>
          <button type="button" className="home-new-chat" onClick={onNewChat}>
            新聊天
          </button>
        </div>
        <nav className="home-session-list" aria-label="会话列表">
          {sessions.map((s) => (
            <button
              key={s.id}
              type="button"
              className={s.id === history.activeSessionId ? 'active' : undefined}
              onClick={() => onSelect(s.id)}
            >
              {s.title}
            </button>
          ))}
        </nav>
        <button
          type="button"
          className={`home-user home-user-btn${mainView === 'profile' ? ' active' : ''}`}
          onClick={() => setMainView('profile')}
        >
          <div className="home-user-avatar">
            <img src={sidebarAvatar} alt="" />
          </div>
          <div className="home-user-meta">
            <div className="home-user-name">{displayName}</div>
            <div className="home-user-sub">点击编辑资料</div>
          </div>
        </button>
      </aside>
      <main className="home-main">
        {mainView === 'profile' ? (
          <ProfilePane
            apiBase={apiBase}
            profile={profile}
            avatarUrl={avatarUrl}
            onBack={() => setMainView('chat')}
            onSaved={handleProfileSaved}
            onLogout={() => void handleLogout()}
            loggingOut={loggingOut}
          />
        ) : (
          <App
            shell="home"
            emptyTitle="我们先从哪里开始呢？"
            userAvatarUrl={avatarUrl}
            userDisplayName={displayName}
          />
        )}
      </main>
    </div>
  );
}
