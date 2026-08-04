import { useEffect, useRef, useState } from 'react';
import avatarBot from './assets/avatar-bot.png';
import { TOKEN_KEY, clearToken, loadToken, saveToken } from './desktopAuth';

export interface BindGateProps {
  /** 后端 API 根地址，如 http://127.0.0.1:8080 */
  apiBase: string;
  /** 绑定成功（含已有有效 token）时回调 */
  onBound: () => void;
}

type Phase = 'checking' | 'binding' | 'error';

interface BindSessionResp {
  ticket?: string;
  bindPageUrl?: string;
  expiresAt?: string;
}

interface BindStatusResp {
  status?: string;
  desktopToken?: string | null;
  wechatUserIdMasked?: string | null;
}

/**
 * 桌面扫码绑定门闸：校验本地 token，或展示口令二维码并轮询直至 CONFIRMED。
 */
export default function BindGate({ apiBase, onBound }: BindGateProps) {
  const [phase, setPhase] = useState<Phase>('checking');
  const [ticket, setTicket] = useState<string | null>(null);
  const [statusText, setStatusText] = useState('正在检查绑定状态…');
  const [error, setError] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);
  const onBoundRef = useRef(onBound);
  onBoundRef.current = onBound;
  const pollTimerRef = useRef<number | null>(null);
  const cancelledRef = useRef(false);

  function stopPoll() {
    if (pollTimerRef.current != null) {
      window.clearInterval(pollTimerRef.current);
      pollTimerRef.current = null;
    }
  }

  async function closeWindow() {
    if (!('__TAURI_INTERNALS__' in window)) return;
    try {
      const { getCurrentWindow } = await import('@tauri-apps/api/window');
      await getCurrentWindow().close();
    } catch (e) {
      console.warn('关闭窗口失败', e);
    }
  }

  async function copyCommand() {
    if (!ticket) return;
    const text = `绑定 ${ticket}`;
    try {
      await navigator.clipboard.writeText(text);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 2000);
    } catch {
      setError('复制失败，请手动选中口令发送到 ClawBot');
    }
  }

  async function startBindFlow() {
    stopPoll();
    setPhase('binding');
    setError(null);
    setTicket(null);
    setCopied(false);
    setStatusText('正在生成绑定码…');

    try {
      const res = await fetch(`${apiBase}/api/desktop/bind/session`, {
        method: 'POST',
      });
      if (!res.ok) {
        throw new Error(`创建绑定会话失败（HTTP ${res.status}）`);
      }
      const data = (await res.json()) as BindSessionResp;
      if (!data.ticket) {
        throw new Error('后端未返回 ticket');
      }
      if (cancelledRef.current) return;
      setTicket(data.ticket);
      setStatusText('请在微信 ClawBot 发送下方口令');
      beginPoll(data.ticket);
    } catch (err) {
      if (cancelledRef.current) return;
      const message =
        err instanceof TypeError && err.message === 'Failed to fetch'
          ? '连不上后端。请先启动：mvn -pl claw-app -am spring-boot:run'
          : err instanceof Error
            ? err.message
            : '创建绑定会话失败';
      setPhase('error');
      setError(message);
      setStatusText('绑定初始化失败');
    }
  }

  function beginPoll(activeTicket: string) {
    stopPoll();

    const tick = async () => {
      try {
        const res = await fetch(
          `${apiBase}/api/desktop/bind/status?ticket=${encodeURIComponent(activeTicket)}`,
        );
        if (!res.ok) {
          setStatusText(`状态查询失败（HTTP ${res.status}）`);
          return;
        }
        const data = (await res.json()) as BindStatusResp;
        const status = (data.status ?? 'UNKNOWN').toUpperCase();

        if (status === 'CONFIRMED' && data.desktopToken) {
          stopPoll();
          saveToken(data.desktopToken);
          setStatusText('绑定成功');
          onBoundRef.current();
          return;
        }
        if (status === 'PENDING') {
          setStatusText('等待微信确认…');
          return;
        }
        if (status === 'EXPIRED') {
          stopPoll();
          setStatusText('绑定码已过期，请重新获取');
          setPhase('error');
          setError('绑定码已过期');
          return;
        }
        setStatusText(`状态：${status}`);
      } catch {
        setStatusText('状态查询暂时失败，将继续重试…');
      }
    };

    void tick();
    pollTimerRef.current = window.setInterval(() => void tick(), 2000);
  }

  useEffect(() => {
    cancelledRef.current = false;

    const bootstrap = async () => {
      const token = loadToken();
      if (!token) {
        await startBindFlow();
        return;
      }

      setPhase('checking');
      setStatusText('正在验证登录状态…');
      try {
        const res = await fetch(`${apiBase}/api/desktop/bind/me`, {
          headers: { Authorization: `Bearer ${token}` },
        });
        if (cancelledRef.current) return;
        if (res.ok) {
          onBoundRef.current();
          return;
        }
        if (res.status === 401) {
          clearToken();
          await startBindFlow();
          return;
        }
        setPhase('error');
        setError(`验证失败（HTTP ${res.status}）`);
        setStatusText('无法验证绑定状态');
      } catch {
        if (cancelledRef.current) return;
        await startBindFlow();
      }
    };

    void bootstrap();

    const onStorage = (e: StorageEvent) => {
      if (e.key === TOKEN_KEY && e.newValue) {
        stopPoll();
        onBoundRef.current();
      }
    };
    window.addEventListener('storage', onStorage);

    return () => {
      cancelledRef.current = true;
      stopPoll();
      window.removeEventListener('storage', onStorage);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [apiBase]);

  const qrSrc = ticket
    ? `${apiBase}/api/desktop/bind/qr.png?ticket=${encodeURIComponent(ticket)}`
    : null;
  const command = ticket ? `绑定 ${ticket}` : '';

  return (
    <div className="bind-gate">
      <div className="bind-card">
        <button
          type="button"
          className="bind-close"
          aria-label="关闭"
          title="关闭"
          onClick={() => void closeWindow()}
        >
          ✕
        </button>

        <div className="bind-brand">
          <img src={avatarBot} alt="" />
          <h1>Kora</h1>
        </div>
        <p className="bind-lead">
          在微信 ClawBot 发送绑定口令即可登录
          <br />
          <span className="bind-lead-sub">（不必打开网页；微信常打不开局域网链接）</span>
        </p>

        {phase === 'checking' && (
          <div className="bind-status" role="status">
            {statusText}
          </div>
        )}

        {(phase === 'binding' || (phase === 'error' && ticket)) && (
          <>
            <div className="bind-command-box">
              <code className="bind-command">{command || '…'}</code>
              <button
                type="button"
                className="bind-copy"
                disabled={!ticket}
                onClick={() => void copyCommand()}
              >
                {copied ? '已复制' : '复制口令'}
              </button>
            </div>

            <div className="bind-qr-wrap">
              {qrSrc ? (
                <img className="bind-qr" src={qrSrc} alt="绑定口令二维码" />
              ) : (
                <div className="bind-qr-placeholder">生成中…</div>
              )}
            </div>
            <p className="bind-ticket-hint">
              可用微信扫码识别上方口令，再粘贴发送到 ClawBot；或直接复制口令发送。
            </p>
            <div className="bind-status" role="status">
              {statusText}
            </div>
          </>
        )}

        {phase === 'error' && (
          <div className="bind-error" role="alert">
            <p>{error ?? '绑定失败'}</p>
            <button type="button" className="bind-retry" onClick={() => void startBindFlow()}>
              重新获取绑定码
            </button>
          </div>
        )}
      </div>
    </div>
  );
}
