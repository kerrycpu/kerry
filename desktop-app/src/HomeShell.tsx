import { useEffect, useMemo, useState } from 'react';
import App from './App';
import BindGate from './BindGate';
import ProfilePane from './ProfilePane';
import Sidebar from './components/Sidebar';
import DashboardView from './views/DashboardView';
import MemoryView from './views/MemoryView';
import SettingsView from './views/SettingsView';
import CapabilityView from './views/CapabilityView';
import LogView from './views/LogView';
import CultureShell from './views/CultureShell';
import avatarBot from './assets/avatar-bot.png';
import avatarUser from './assets/avatar-user.png';
import {
  FOCUS_SESSION_KEY,
  createSession,
  deleteSession,
  loadHistory,
  saveHistory,
  setActiveSession,
} from './chatHistory';
import type { ChatHistoryState } from './chatTypes';
import { TOKEN_KEY, authHeaders, clearToken, loadToken } from './desktopAuth';
import { clearProfileCache, type ProfileSnapshot } from './desktopProfile';
import { useDesktopProfile } from './useDesktopProfile';
import { apiBase as resolveApiBase } from './services/api';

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
  try { localStorage.removeItem(FOCUS_SESSION_KEY); } catch { /* ignore */ }
  window.dispatchEvent(new Event('desktop-history-changed'));
  return true;
}

export default function HomeShell() {
  const [bound, setBound] = useState(() => !!loadToken());
  const [history, setHistory] = useState<ChatHistoryState>(loadHistory);
  const [loggingOut, setLoggingOut] = useState(false);
  const [mainView, setMainView] = useState('chat');

  const apiBase = useMemo(() => resolveApiBase(), []);
  const { profile, avatarUrl, refresh } = useDesktopProfile(apiBase);

  function handleBound() { setBound(true); void refresh(); }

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
    } catch { /* 本地仍清除 */ }
    finally {
      clearToken();
      clearProfileCache();
      setMainView('chat');
      setBound(false);
      setLoggingOut(false);
    }
  }

  function handleProfileSaved(_snapshot: ProfileSnapshot) { void refresh(); }

  useEffect(() => {
    const onStorage = (e: StorageEvent) => {
      if (e.key !== TOKEN_KEY) return;
      if (e.newValue) { setBound(true); void refresh(); }
      else { setBound(false); setMainView('chat'); }
    };
    window.addEventListener('storage', onStorage);
    return () => window.removeEventListener('storage', onStorage);
  }, [refresh]);

  useEffect(() => {
    const refreshHistory = () => setHistory(loadHistory());
    const consumeFocus = (fromUrl = false) => {
      if (applyPendingFocus(fromUrl)) refreshHistory();
    };
    const onStorage = () => { consumeFocus(false); refreshHistory(); };
    const onVisibility = () => {
      if (document.visibilityState === 'visible') consumeFocus(false);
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
    setTimeout(() => window.dispatchEvent(new Event('desktop-chat-visible')), 0);
  }

  function onSelectSession(id: string) {
    const state = setActiveSession(loadHistory(), id);
    saveHistory(state);
    setHistory(state);
    setMainView('chat');
    window.dispatchEvent(new Event('desktop-history-changed'));
    setTimeout(() => window.dispatchEvent(new Event('desktop-chat-visible')), 0);
  }

  function handleDeleteSession(id: string) {
    if (history.sessions.length <= 1) return; // 至少保留一个
    const state = deleteSession(loadHistory(), id);
    saveHistory(state);
    setHistory(state);
    window.dispatchEvent(new Event('desktop-history-changed'));
  }

  function handleUnbind() {
    clearToken();
    clearProfileCache();
    setBound(false);
    setMainView('chat');
  }

  if (!bound) {
    return <BindGate apiBase={apiBase} onBound={handleBound} />;
  }

  const displayName = profile?.displayName || '已绑定用户';
  const sidebarAvatar = avatarUrl || avatarUser;
  const sessions = [...history.sessions].sort((a, b) => b.updatedAt - a.updatedAt);

  return (
    <div className="home-shell">
      {/* 侧边栏 */}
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
            <div key={s.id} className="session-row">
              <button
                type="button"
                className={s.id === history.activeSessionId ? 'active' : undefined}
                onClick={() => onSelectSession(s.id)}
              >
                {s.title}
              </button>
              <button
                type="button"
                className="session-del"
                title="删除会话"
                onClick={(e) => { e.stopPropagation(); handleDeleteSession(s.id); }}
              >
                ✕
              </button>
            </div>
          ))}
        </nav>

        <Sidebar active={mainView} onNavigate={(v) => {
          setMainView(v);
          if (v === 'chat') setTimeout(() => window.dispatchEvent(new Event('desktop-chat-visible')), 0);
        }} />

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

      {/* 主区域 */}
      <main className="home-main">
        {mainView === 'profile' ? (
          <ProfilePane
            apiBase={apiBase}
            profile={profile}
            avatarUrl={avatarUrl}
            onBack={() => { setMainView('chat'); setTimeout(() => window.dispatchEvent(new Event('desktop-chat-visible')), 0); }}
            onSaved={handleProfileSaved}
            onLogout={() => void handleLogout()}
            loggingOut={loggingOut}
          />
        ) : mainView === 'dashboard' ? (
          <DashboardView />
        ) : mainView === 'memory' ? (
          <MemoryView />
        ) : mainView === 'settings' ? (
          <SettingsView onUnbind={handleUnbind} />
        ) : mainView === 'capabilities' ? (
          <CapabilityView />
        ) : mainView === 'logs' ? (
          <LogView />
        ) : mainView === 'culture' ? (
          <CultureShell />
        ) : null}

        <div style={{ display: mainView === 'chat' ? 'flex' : 'none', flex: 1, minHeight: 0, flexDirection: 'column' }}>
          <App
            shell="home"
            emptyTitle="我们先从哪里开始呢？"
            userAvatarUrl={avatarUrl}
            userDisplayName={displayName}
          />
        </div>
      </main>
    </div>
  );
}
