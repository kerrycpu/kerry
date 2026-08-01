import { FormEvent, useEffect, useMemo, useState } from 'react';

type Role = 'user' | 'assistant';

interface ChatMessage {
  id: string;
  role: Role;
  content: string;
  error?: boolean;
}

const SESSION_KEY = 'desktop-agent-session-id';

const QUICK_EMOJIS = ['😀', '😂', '🥰', '😎', '🤔', '👍', '🎉', '❤️', '🐱', '🍔'];

function loadSessionId(): string {
  const saved = localStorage.getItem(SESSION_KEY);
  if (saved) return saved;
  const id = crypto.randomUUID();
  localStorage.setItem(SESSION_KEY, id);
  return id;
}

export default function App() {
  const [sessionId] = useState(loadSessionId);
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [input, setInput] = useState('');
  const [loading, setLoading] = useState(false);

  const apiBase = useMemo(
    () =>
      import.meta.env.VITE_API_BASE_URL ||
      (typeof window !== 'undefined' && '__TAURI_INTERNALS__' in window
        ? 'http://127.0.0.1:8080'
        : ''),
    [],
  );

  useEffect(() => {
    document.title = '306 Agent Desktop';
  }, []);

  async function onSubmit(e: FormEvent) {
    e.preventDefault();
    const text = input.trim();
    if (!text || loading) return;

    const userId = crypto.randomUUID();
    const assistantId = crypto.randomUUID();
    setMessages((prev) => [
      ...prev,
      { id: userId, role: 'user', content: text },
      { id: assistantId, role: 'assistant', content: '' },
    ]);
    setInput('');
    setLoading(true);

    try {
      const res = await fetch(`${apiBase}/api/desktop/chat/stream`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ sessionId, message: text }),
      });
      if (!res.ok || !res.body) {
        throw new Error(`HTTP ${res.status}`);
      }

      const reader = res.body.getReader();
      const decoder = new TextDecoder();
      let buffer = '';

      while (true) {
        const { done, value } = await reader.read();
        if (done) break;
        buffer += decoder.decode(value, { stream: true });
        const lines = buffer.split('\n');
        buffer = lines.pop() ?? '';

        for (const line of lines) {
          if (!line.trim()) continue;
          const event = JSON.parse(line) as {
            type: string;
            message?: string;
            content?: string;
          };
          if (event.type === 'delta' && event.content) {
            setMessages((prev) =>
              prev.map((m) =>
                m.id === assistantId
                  ? { ...m, content: m.content + event.content }
                  : m,
              ),
            );
          } else if (event.type === 'done' && event.content) {
            setMessages((prev) =>
              prev.map((m) =>
                m.id === assistantId ? { ...m, content: event.content! } : m,
              ),
            );
          } else if (event.type === 'error') {
            setMessages((prev) =>
              prev.map((m) =>
                m.id === assistantId
                  ? {
                      ...m,
                      content: event.message ?? '请求失败',
                      error: true,
                    }
                  : m,
              ),
            );
          }
        }
      }
    } catch (err) {
      const message =
        err instanceof TypeError && err.message === 'Failed to fetch'
          ? '连不上后端。请先启动：mvn spring-boot:run'
          : err instanceof Error
            ? err.message
            : '网络错误';
      setMessages((prev) =>
        prev.map((m) =>
          m.id === assistantId
            ? { ...m, content: message, error: true }
            : m,
        ),
      );
    } finally {
      setLoading(false);
    }
  }

  return (
    <div className="app">
      <header className="header">
        <div className="avatar">🤖</div>
        <div>
          <h1>306 Agent</h1>
          <p>你的贴心小助手 · 会话 {sessionId.slice(0, 8)}</p>
        </div>
      </header>

      <div className="messages">
        {messages.map((m) => (
          <div
            key={m.id}
            className={`bubble ${m.role}${m.error ? ' error' : ''}`}
          >
            {m.content ? (
              m.content
            ) : loading && m.role === 'assistant' ? (
              <span className="typing">
                <span />
                <span />
                <span />
              </span>
            ) : (
              ''
            )}
          </div>
        ))}
      </div>

      <div className="composer-wrap">
        <div className="emoji-row">
          {QUICK_EMOJIS.map((emoji) => (
            <button
              key={emoji}
              type="button"
              onClick={() => setInput((v) => v + emoji)}
              aria-label={emoji}
            >
              {emoji}
            </button>
          ))}
        </div>
        <form className="composer" onSubmit={onSubmit}>
          <input
            value={input}
            onChange={(e) => setInput(e.target.value)}
            placeholder="说点什么吧…"
            disabled={loading}
          />
          <button
            className="send"
            type="submit"
            disabled={loading || !input.trim()}
            aria-label="发送"
          >
            🚀
          </button>
        </form>
      </div>
    </div>
  );
}
