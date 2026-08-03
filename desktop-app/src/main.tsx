import { StrictMode, useEffect, useMemo, useState } from 'react';
import { createRoot } from 'react-dom/client';
import { getCurrentWindow } from '@tauri-apps/api/window';
import App from './App';
import BallShell from './BallShell';
import BindGate from './BindGate';
import HomeShell from './HomeShell';
import { TOKEN_KEY, loadToken } from './desktopAuth';
import './index.css';

function isTauriRuntime(): boolean {
  return typeof window !== 'undefined' && '__TAURI_INTERNALS__' in window;
}

/**
 * 是否渲染聊天浮层：优先 URL ?view=chat，其次窗口 label。
 */
function isChatView(): boolean {
  const params = new URLSearchParams(window.location.search);
  if (params.get('view') === 'chat') return true;
  try {
    return getCurrentWindow().label === 'chat';
  } catch {
    return false;
  }
}

/**
 * 是否渲染主界面：优先 URL ?view=home，其次窗口 label。
 */
function isHomeView(): boolean {
  const params = new URLSearchParams(window.location.search);
  if (params.get('view') === 'home') return true;
  try {
    return getCurrentWindow().label === 'home';
  } catch {
    return false;
  }
}

function resolveApiBase(): string {
  return (
    import.meta.env.VITE_API_BASE_URL ||
    (isTauriRuntime() ? 'http://127.0.0.1:8080' : '')
  );
}

/**
 * 浮层聊天入口：无 token 时同样走 BindGate，便于任一窗口完成绑定。
 */
function ChatFloatRoot() {
  const [bound, setBound] = useState(() => !!loadToken());
  const apiBase = useMemo(() => resolveApiBase(), []);

  useEffect(() => {
    const onStorage = (e: StorageEvent) => {
      if (e.key !== TOKEN_KEY) return;
      setBound(!!e.newValue);
    };
    window.addEventListener('storage', onStorage);
    return () => window.removeEventListener('storage', onStorage);
  }, []);

  if (!bound) {
    return (
      <div className="bind-gate-float">
        <BindGate apiBase={apiBase} onBound={() => setBound(true)} />
      </div>
    );
  }
  return <App embedded />;
}

function Root() {
  // 浏览器：默认主界面；?view=chat 走嵌入式 App 便于调试浮层
  if (!isTauriRuntime()) {
    if (isChatView()) {
      document.body.classList.add('mode-chat');
      return <ChatFloatRoot />;
    }
    document.body.classList.add('mode-home');
    return <HomeShell />;
  }

  if (isHomeView()) {
    document.documentElement.classList.add('mode-home');
    document.body.classList.add('mode-home');
    return <HomeShell />;
  }

  if (isChatView()) {
    document.documentElement.classList.add('mode-chat-float');
    document.body.classList.add('mode-chat-float');
    return <ChatFloatRoot />;
  }

  document.documentElement.classList.add('mode-ball');
  document.body.classList.add('mode-ball');
  return <BallShell />;
}

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <Root />
  </StrictMode>,
);
