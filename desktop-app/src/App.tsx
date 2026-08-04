import {
  ClipboardEvent,
  DragEvent,
  FormEvent,
  KeyboardEvent,
  useEffect,
  useMemo,
  useRef,
  useState,
} from 'react';
import { flushSync } from 'react-dom';
import avatarBot from './assets/avatar-bot.png';
import avatarUser from './assets/avatar-user.png';
import {
  loadHistory,
  saveHistory,
  setActiveSession,
  upsertMessages,
} from './chatHistory';
import type { ChatMessage, MsgKind } from './chatTypes';
import { AttachIcon, MicIcon, StopIcon } from './ComposerIcons';
import MarkdownText from './components/MarkdownText';
import { authHeaders, loadToken } from './desktopAuth';
import { useDesktopProfile } from './useDesktopProfile';
import { apiBase as resolveApiBase } from './services/api';

const AUDIO_EXT = /\.(mp3|wav|m4a|aac|ogg)$/i;

/** 正文打字机：每批字符数 / 间隔（越大越慢） */
const TYPEWRITER_CHARS = 3;
const TYPEWRITER_MS = 16;

/** 浅层序列化比较消息列表，避免 save→sync 无意义回写。 */
function messagesEqual(a: ChatMessage[], b: ChatMessage[]): boolean {
  if (a === b) return true;
  if (a.length !== b.length) return false;
  return JSON.stringify(a) === JSON.stringify(b);
}

const SUPPORTED_FILE_EXT = new Set([
  '.pdf', '.docx',
  '.txt', '.md', '.csv', '.json', '.xml', '.html', '.htm',
  '.java', '.js', '.ts', '.py', '.go', '.sql', '.yaml', '.yml', '.properties',
]);

const ACCEPT_ATTR =
  'image/*,.pdf,.docx,.txt,.md,.csv,.json,.xml,.html,.htm,.java,.js,.ts,.py,.go,.sql,.yaml,.yml,.properties';

interface PendingAttachment {
  kind: 'image' | 'file';
  fileName: string;
  base64: string;
  dataUrl?: string;
}

const SUGGESTIONS = [
  '北京今天天气怎么样',
  '帮我查一下明天上海到北京的高铁',
  '今天有什么新闻',
  '武汉有什么好玩的',
];

function mimeOf(fileName: string): string {
  const ext = fileName.split('.').pop()?.toLowerCase() ?? '';
  const map: Record<string, string> = {
    png: 'image/png', jpg: 'image/jpeg', jpeg: 'image/jpeg', gif: 'image/gif', webp: 'image/webp',
    mp3: 'audio/mpeg', wav: 'audio/wav', m4a: 'audio/mp4', aac: 'audio/aac', ogg: 'audio/ogg',
    pdf: 'application/pdf', txt: 'text/plain', md: 'text/markdown', json: 'application/json',
  };
  return map[ext] ?? 'application/octet-stream';
}

export interface AppProps {
  /** 嵌入悬浮球面板时为 true：高度填满面板而非 100vh */
  embedded?: boolean;
  /**
   * 壳形态：`float` 显示 ✕+↗；`home` 隐藏浮层顶栏按钮。
   * 未指定时：`embedded` 视为 float，否则为独立页。
   */
  shell?: 'float' | 'home';
  /** 空会话欢迎标题；home 壳可传入定制文案 */
  emptyTitle?: string;
  /** 忙碌态变化（加载 / 录音 / 转写），供悬浮球脉冲 */
  onBusyChange?: (busy: boolean) => void;
  /** 探测到后端不可达时回调（如 Failed to fetch） */
  onOfflineChange?: (offline: boolean) => void;
  /** 用户头像 URL（主壳传入）；未传时自行拉取 */
  userAvatarUrl?: string | null;
  /** 用户显示名（预留，气泡暂不展示名称） */
  userDisplayName?: string | null;
}

export default function App({
  embedded = false,
  shell,
  emptyTitle = '有什么可以帮你的？',
  onBusyChange,
  onOfflineChange,
  userAvatarUrl,
  userDisplayName: _userDisplayName,
}: AppProps = {}) {
  const floatChrome = shell === 'float' || (shell !== 'home' && embedded);

  const [sessionId, setSessionId] = useState(() => loadHistory().activeSessionId);
  const [messages, setMessages] = useState<ChatMessage[]>(() => {
    const h = loadHistory();
    return h.sessions.find((s) => s.id === h.activeSessionId)?.messages ?? [];
  });
  const [input, setInput] = useState('');
  const [loading, setLoading] = useState(false);
  const [recording, setRecording] = useState(false);
  const [transcribing, setTranscribing] = useState(false);
  const [voiceOrigin, setVoiceOrigin] = useState(false);
  const [ttsPlayingId, setTtsPlayingId] = useState<string | null>(null);
  const [pendingAttachment, setPendingAttachment] = useState<PendingAttachment | null>(null);
  const [dragActive, setDragActive] = useState(false);
  const scrollRef = useRef<HTMLDivElement>(null);
  const fileInputRef = useRef<HTMLInputElement>(null);
  const abortRef = useRef<AbortController | null>(null);
  const dragDepthRef = useRef(0);
  /** 供稳定 sync 监听器读取最新值 */
  const sessionIdRef = useRef(sessionId);
  const messagesRef = useRef(messages);
  const loadingRef = useRef(loading);
  /**
   * 最近一次 inbound sync 写入的 messages JSON。
   * persist 仅在当前 messages 与之相等时跳过，避免吞掉其后的本地保存。
   */
  const lastAppliedRemoteJsonRef = useRef<string | null>(null);
  const recorderRef = useRef<{
    ctx: AudioContext;
    stream: MediaStream;
    chunks: Float32Array[];
  } | null>(null);
  const audioRef = useRef<HTMLAudioElement | null>(null);
  const typeQueueRef = useRef<string[]>([]);
  const typeTimerRef = useRef<number | null>(null);
  const typeAssistantIdRef = useRef<string | null>(null);
  /** done 事件全文；打字机刷完后再校正，避免抢跑 */
  const pendingDoneContentRef = useRef<string | null>(null);

  sessionIdRef.current = sessionId;
  messagesRef.current = messages;
  loadingRef.current = loading;

  function stopTypewriter() {
    if (typeTimerRef.current != null) {
      window.clearTimeout(typeTimerRef.current);
      typeTimerRef.current = null;
    }
    typeQueueRef.current = [];
    typeAssistantIdRef.current = null;
  }

  function waitTypewriterIdle(): Promise<void> {
    return new Promise((resolve) => {
      const tick = () => {
        if (typeQueueRef.current.length === 0 && typeTimerRef.current == null) {
          resolve();
          return;
        }
        window.setTimeout(tick, 20);
      };
      tick();
    });
  }

  /**
   * 将正文增量排入打字机队列，放慢上屏速度。
   *
   * @param assistantId 助手消息 id
   * @param chunk 增量
   * @param streamSessionId 流所属会话
   */
  function enqueueTypedDelta(
    assistantId: string,
    chunk: string,
    streamSessionId: string,
  ) {
    typeAssistantIdRef.current = assistantId;
    for (const ch of chunk) {
      typeQueueRef.current.push(ch);
    }
    const pump = () => {
      if (sessionIdRef.current !== streamSessionId) {
        stopTypewriter();
        return;
      }
      if (typeQueueRef.current.length === 0) {
        typeTimerRef.current = null;
        return;
      }
      const batch = typeQueueRef.current.splice(0, TYPEWRITER_CHARS).join('');
      flushSync(() => {
        setMessages((prev) =>
          prev.map((m) =>
            m.id === assistantId ? { ...m, content: m.content + batch } : m,
          ),
        );
      });
      typeTimerRef.current = window.setTimeout(pump, TYPEWRITER_MS);
    };
    if (typeTimerRef.current == null) {
      pump();
    }
  }

  const apiBase = useMemo(() => resolveApiBase(), []);

  const selfProfile = useDesktopProfile(apiBase);
  const resolvedUserAvatar =
    userAvatarUrl !== undefined ? userAvatarUrl : selfProfile.avatarUrl;
  const userAvatarSrc = resolvedUserAvatar || avatarUser;

  useEffect(() => {
    document.title = 'Kora';
  }, []);

  useEffect(() => {
    onBusyChange?.(loading || recording || transcribing);
  }, [loading, recording, transcribing, onBusyChange]);

  // 自动滚底（流式时仅在用户处于底部才跟滚）
  const scrollToBottom = (smooth: boolean) => {
    const el = scrollRef.current;
    if (!el) return;
    el.scrollTo({ top: el.scrollHeight, behavior: smooth ? 'smooth' : 'auto' });
  };

  useEffect(() => {
    const el = scrollRef.current;
    if (!el) return;
    const atBottom = el.scrollHeight - el.scrollTop - el.clientHeight < 80;
    if (loading && !atBottom) return;
    scrollToBottom(!loading);
  }, [messages, loading]);

  // 从其他面板切回聊天时滚到底
  useEffect(() => {
    const onVisible = () => {
      // 延迟等 DOM 渲染完成
      setTimeout(() => scrollToBottom(false), 50);
    };
    window.addEventListener('desktop-chat-visible', onVisible);
    return () => window.removeEventListener('desktop-chat-visible', onVisible);
  }, []);

  // 持久化：流式进行中不写 localStorage（否则每 delta 卡主线程，看起来不像流式）
  useEffect(() => {
    if (loading) return;
    const json = JSON.stringify(messages);
    if (json === lastAppliedRemoteJsonRef.current) {
      return;
    }
    const titleHint = messages.find(
      (m) => m.role === 'user' && m.content.trim(),
    )?.content;
    const next = setActiveSession(
      upsertMessages(loadHistory(), sessionId, messages, titleHint),
      sessionId,
    );
    saveHistory(next);
    window.dispatchEvent(new Event('desktop-history-changed'));
  }, [sessionId, messages, loading]);

  // 多窗同步
  useEffect(() => {
    const sync = () => {
      const h = loadHistory();
      const currentSessionId = sessionIdRef.current;
      if (h.activeSessionId !== currentSessionId) {
        // 用户切换了会话 → 中断当前流式请求
        abortRef.current?.abort();
        stopTypewriter();
        const nextMessages =
          h.sessions.find((s) => s.id === h.activeSessionId)?.messages ?? [];
        lastAppliedRemoteJsonRef.current = JSON.stringify(nextMessages);
        setSessionId(h.activeSessionId);
        setMessages(nextMessages);
        setLoading(false);
        return;
      }
      if (loadingRef.current) return;
      const remote =
        h.sessions.find((s) => s.id === currentSessionId)?.messages ?? [];
      if (!messagesEqual(remote, messagesRef.current)) {
        lastAppliedRemoteJsonRef.current = JSON.stringify(remote);
        setMessages(remote);
      }
    };
    window.addEventListener('storage', sync);
    window.addEventListener('desktop-history-changed', sync);
    return () => {
      window.removeEventListener('storage', sync);
      window.removeEventListener('desktop-history-changed', sync);
    };
  }, []);

  function patchMessage(
    id: string,
    patch: Partial<ChatMessage>,
    streamSessionId?: string,
  ) {
    if (
      streamSessionId !== undefined
      && sessionIdRef.current !== streamSessionId
    ) {
      return;
    }
    setMessages((prev) => prev.map((m) => (m.id === id ? { ...m, ...patch } : m)));
  }

  function pushStatus(text: string) {
    setMessages((prev) => [
      ...prev,
      { id: crypto.randomUUID(), role: 'assistant', kind: 'status', content: text },
    ]);
  }

  async function send(text: string, viaVoice: boolean) {
    const trimmed = text.trim();
    const attachment = pendingAttachment;
    if ((!trimmed && !attachment) || loading) return;

    const streamSessionId = sessionId;
    const userId = crypto.randomUUID();
    const assistantId = crypto.randomUUID();
    setMessages((prev) => [
      ...prev,
      {
        id: userId,
        role: 'user',
        kind: attachment?.kind ?? 'text',
        content: trimmed,
        fileName: attachment?.fileName,
        mediaUrl: attachment?.dataUrl,
      },
      {
        id: assistantId,
        role: 'assistant',
        kind: 'text',
        content: '',
        thinking: '',
        thinkingOpen: true,
        thinkingDone: false,
      },
    ]);
    setInput('');
    setVoiceOrigin(false);
    setPendingAttachment(null);
    setLoading(true);
    stopTypewriter();
    pendingDoneContentRef.current = null;

    // 中断上一次流式请求
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;

    try {
      if (!loadToken()) {
        throw new Error('尚未绑定微信，请先扫码登录');
      }
      const res = await fetch(`${apiBase}/api/desktop/chat/stream`, {
        method: 'POST',
        headers: authHeaders({ 'Content-Type': 'application/json' }),
        signal: controller.signal,
        body: JSON.stringify({
          sessionId: streamSessionId,
          message: trimmed,
          viaVoice,
          imageBase64: attachment?.kind === 'image' ? attachment.base64 : undefined,
          fileName: attachment?.kind === 'file' ? attachment.fileName : undefined,
          fileBase64: attachment?.kind === 'file' ? attachment.base64 : undefined,
        }),
      });
      if (!res.ok || !res.body) {
        if (res.status === 401) {
          throw new Error('登录已失效，请重新扫码绑定');
        }
        throw new Error(`HTTP ${res.status}`);
      }
      onOfflineChange?.(false);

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
          if (sessionIdRef.current !== streamSessionId) continue;
          const event = JSON.parse(line) as {
            type: string;
            message?: string;
            content?: string;
          };
          handleEvent(event, assistantId, streamSessionId);
        }
      }
      await waitTypewriterIdle();
      const doneContent = pendingDoneContentRef.current;
      pendingDoneContentRef.current = null;
      flushSync(() => {
        setMessages((prev) =>
          prev.map((m) => {
            if (m.id !== assistantId) return m;
            return {
              ...m,
              ...(doneContent != null && m.content !== doneContent
                ? { content: doneContent }
                : {}),
              thinkingDone: true,
              thinkingOpen: false,
            };
          }),
        );
      });
    } catch (err) {
      stopTypewriter();
      pendingDoneContentRef.current = null;
      // 用户切换会话导致的中断，静默处理
      if (err instanceof DOMException && err.name === 'AbortError') {
        // 不显示错误，由 session 切换逻辑接管
      } else {
        const failedFetch =
          err instanceof TypeError && err.message === 'Failed to fetch';
        if (failedFetch) onOfflineChange?.(true);
        const message = failedFetch
          ? '连不上后端。请先启动：mvn spring-boot:run'
          : err instanceof Error
            ? err.message
            : '网络错误';
        patchMessage(assistantId, { content: message, error: true }, streamSessionId);
      }
    } finally {
      setLoading(false);
      abortRef.current = null;
    }
  }

  function handleEvent(
    event: { type: string; message?: string; content?: string },
    assistantId: string,
    streamSessionId: string,
  ) {
    if (sessionIdRef.current !== streamSessionId) return;
    switch (event.type) {
      case 'thinking':
        if (event.content) {
          flushSync(() => {
            setMessages((prev) =>
              prev.map((m) =>
                m.id === assistantId
                  ? {
                      ...m,
                      thinking: (m.thinking ?? '') + event.content,
                      thinkingOpen: true,
                      thinkingDone: false,
                    }
                  : m,
              ),
            );
          });
        }
        break;
      case 'delta':
        if (event.content) {
          flushSync(() => {
            setMessages((prev) =>
              prev.map((m) =>
                m.id === assistantId
                  ? { ...m, thinkingDone: true }
                  : m,
              ),
            );
          });
          enqueueTypedDelta(assistantId, event.content, streamSessionId);
        }
        break;
      case 'done':
        if (event.content) {
          pendingDoneContentRef.current = event.content;
          if (typeQueueRef.current.length === 0 && typeTimerRef.current == null) {
            patchMessage(
              assistantId,
              { content: event.content, thinkingDone: true, thinkingOpen: false },
              streamSessionId,
            );
          }
        }
        break;
      case 'error':
        stopTypewriter();
        patchMessage(
          assistantId,
          { content: event.message ?? '请求失败', error: true, thinkingDone: true },
          streamSessionId,
        );
        break;
      case 'image':
      case 'file': {
        const fileName = event.message ?? 'unknown';
        const mime = mimeOf(fileName);
        const mediaUrl = `data:${mime};base64,${event.content ?? ''}`;
        const kind: MsgKind =
          event.type === 'image' ? 'image' : AUDIO_EXT.test(fileName) ? 'audio' : 'file';
        setMessages((prev) => [
          ...prev,
          {
            id: crypto.randomUUID(),
            role: 'assistant',
            kind,
            content: '',
            fileName,
            mediaUrl,
          },
        ]);
        break;
      }
      case 'status':
        if (event.message === 'thinking') {
          flushSync(() => {
            setMessages((prev) =>
              prev.map((m) =>
                m.id === assistantId
                  ? {
                      ...m,
                      thinkingOpen: true,
                      thinkingDone: false,
                      thinking: m.thinking ?? '',
                    }
                  : m,
              ),
            );
          });
        } else if (
          event.message
          && event.message !== 'accepted'
          && !event.message.startsWith('image-too-large')
          && !event.message.startsWith('file-too-large')
        ) {
          // 工具/阶段提示并入思考区，更像「过程」
          flushSync(() => {
            setMessages((prev) =>
              prev.map((m) =>
                m.id === assistantId
                  ? {
                      ...m,
                      thinkingOpen: true,
                      thinkingDone: false,
                      thinking:
                        (m.thinking ? `${m.thinking}\n` : '') + `· ${event.message}`,
                    }
                  : m,
              ),
            );
          });
        }
        break;
    }
  }

  async function toggleRecord() {
    if (recording) {
      stopRecord();
      return;
    }
    try {
      const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
      const ctx = new AudioContext();
      const source = ctx.createMediaStreamSource(stream);
      const processor = ctx.createScriptProcessor(4096, 1, 1);
      const chunks: Float32Array[] = [];
      processor.onaudioprocess = (e) => {
        chunks.push(new Float32Array(e.inputBuffer.getChannelData(0)));
      };
      source.connect(processor);
      processor.connect(ctx.destination);
      recorderRef.current = { ctx, stream, chunks };
      setRecording(true);
    } catch {
      pushStatus('无法使用麦克风：请检查系统授权');
    }
  }

  async function stopRecord() {
    const rec = recorderRef.current;
    recorderRef.current = null;
    setRecording(false);
    if (!rec) return;

    rec.stream.getTracks().forEach((t) => t.stop());
    const sampleRate = rec.ctx.sampleRate;
    void rec.ctx.close();

    const total = rec.chunks.reduce((n, c) => n + c.length, 0);
    if (total === 0) return;
    const merged = new Float32Array(total);
    let offset = 0;
    for (const c of rec.chunks) {
      merged.set(c, offset);
      offset += c.length;
    }

    const pcm = toPcm16(resample(merged, sampleRate, 16000));
    setTranscribing(true);
    try {
      const res = await fetch(`${apiBase}/api/desktop/asr`, {
        method: 'POST',
        headers: authHeaders({ 'Content-Type': 'application/octet-stream' }),
        body: pcm,
      });
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      const data = (await res.json()) as { text?: string };
      if (data.text) {
        setInput(data.text);
        setVoiceOrigin(true);
      } else {
        pushStatus('没听清，请再说一次');
      }
    } catch {
      pushStatus('语音识别失败，请检查后端是否启动');
    } finally {
      setTranscribing(false);
    }
  }

  function pickFile(file: File | undefined) {
    if (!file) return;
    if (file.size > 10 * 1024 * 1024) {
      pushStatus('文件过大，最大支持 10MB');
      return;
    }
    const isImage = file.type.startsWith('image/');
    if (!isImage) {
      const ext = '.' + (file.name.split('.').pop()?.toLowerCase() ?? '');
      if (!SUPPORTED_FILE_EXT.has(ext)) {
        pushStatus(`暂不支持 ${ext} 格式，支持 PDF、DOCX、TXT/MD/CSV/JSON 及常见代码文件`);
        return;
      }
    }
    const reader = new FileReader();
    reader.onload = () => {
      const dataUrl = reader.result as string;
      setPendingAttachment({
        kind: isImage ? 'image' : 'file',
        fileName: file.name,
        base64: dataUrl.split(',')[1] ?? '',
        dataUrl: isImage ? dataUrl : undefined,
      });
    };
    reader.readAsDataURL(file);
  }

  function onPaste(e: ClipboardEvent<HTMLTextAreaElement>) {
    const item = Array.from(e.clipboardData.items).find((i) => i.kind === 'file');
    if (item) {
      e.preventDefault();
      pickFile(item.getAsFile() ?? undefined);
    }
  }

  function onDragEnter(e: DragEvent) {
    e.preventDefault();
    dragDepthRef.current += 1;
    if (e.dataTransfer.types.includes('Files')) setDragActive(true);
  }

  function onDragLeave(e: DragEvent) {
    e.preventDefault();
    dragDepthRef.current = Math.max(0, dragDepthRef.current - 1);
    if (dragDepthRef.current === 0) setDragActive(false);
  }

  function onDrop(e: DragEvent) {
    e.preventDefault();
    dragDepthRef.current = 0;
    setDragActive(false);
    pickFile(e.dataTransfer.files?.[0]);
  }

  async function toggleTts(msg: ChatMessage) {
    if (ttsPlayingId === msg.id) {
      audioRef.current?.pause();
      audioRef.current = null;
      setTtsPlayingId(null);
      return;
    }
    audioRef.current?.pause();
    setTtsPlayingId(msg.id);
    try {
      const res = await fetch(`${apiBase}/api/desktop/tts`, {
        method: 'POST',
        headers: authHeaders({ 'Content-Type': 'application/json' }),
        body: JSON.stringify({ text: msg.content }),
      });
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      const blob = await res.blob();
      const url = URL.createObjectURL(blob);
      const audio = new Audio(url);
      audioRef.current = audio;
      audio.onended = () => {
        URL.revokeObjectURL(url);
        audioRef.current = null;
        setTtsPlayingId(null);
      };
      await audio.play();
    } catch {
      setTtsPlayingId(null);
      pushStatus('语音合成不可用（TTS 未配置或后端异常）');
    }
  }

  function onSubmit(e: FormEvent) {
    e.preventDefault();
    send(input, voiceOrigin);
  }

  function onKeyDown(e: KeyboardEvent<HTMLTextAreaElement>) {
    if (e.key === 'Enter' && !e.shiftKey && !e.nativeEvent.isComposing) {
      e.preventDefault();
      send(input, voiceOrigin);
    }
  }

  function renderBody(m: ChatMessage) {
    switch (m.kind) {
      case 'image':
        return (
          <>
            <img className="msg-img" src={m.mediaUrl} alt={m.fileName} />
            {m.content && <div className="msg-img-caption">{m.content}</div>}
          </>
        );
      case 'audio':
        return (
          <div className="voice-bubble">
            <span className="voice-icon">🔊</span>
            <audio controls preload="none" src={m.mediaUrl} />
          </div>
        );
      case 'file':
        return m.role === 'user' ? (
          <div className="file-card">
            <span className="file-icon">📄</span>
            <span className="file-name">{m.fileName}</span>
          </div>
        ) : (
          <a className="file-card" href={m.mediaUrl} download={m.fileName}>
            <span className="file-icon">📄</span>
            <span className="file-name">{m.fileName}</span>
            <span className="file-action">下载</span>
          </a>
        );
      case 'status':
        return <span className="status-line">{m.content}</span>;
      default: {
        const showThinking =
          m.role === 'assistant'
          && !m.error
          && (Boolean(m.thinking?.trim()) || m.thinkingDone === false);
        return (
          <>
            {showThinking && (
              <details
                className={`thinking-block${m.thinkingDone === false ? ' thinking-live' : ''}`}
                open={m.thinkingOpen ?? m.thinkingDone === false}
                onToggle={(e) => {
                  const open = (e.currentTarget as HTMLDetailsElement).open;
                  setMessages((prev) =>
                    prev.map((x) =>
                      x.id === m.id ? { ...x, thinkingOpen: open } : x,
                    ),
                  );
                }}
              >
                <summary>
                  {m.thinkingDone === false ? '思考中…' : '思考过程'}
                </summary>
                <div className="thinking-body">
                  {m.thinking?.trim()
                    ? m.thinking
                    : '正在分析你的问题，组织回答…'}
                </div>
              </details>
            )}
            {m.content ? (
              <>
                <div className="msg-text">
                  <MarkdownText text={m.content} />
                  {loading
                    && typeAssistantIdRef.current === m.id
                    && typeQueueRef.current.length > 0 && (
                      <span className="stream-caret" aria-hidden />
                    )}
                </div>
                {m.role === 'assistant' && !m.error && (
                  <button
                    type="button"
                    className={`tts-btn${ttsPlayingId === m.id ? ' playing' : ''}`}
                    onClick={() => toggleTts(m)}
                    title={ttsPlayingId === m.id ? '停止' : '朗读'}
                  >
                    {ttsPlayingId === m.id ? '⏸' : '🔊'}
                  </button>
                )}
              </>
            ) : loading && m.role === 'assistant' && !showThinking ? (
              <span className="typing">
                <span />
                <span />
                <span />
              </span>
            ) : null}
          </>
        );
      }
    }
  }

  async function closeChatWindow() {
    if (!floatChrome || !('__TAURI_INTERNALS__' in window)) return;
    const { getCurrentWindow } = await import('@tauri-apps/api/window');
    try {
      await getCurrentWindow().close();
    } catch (e) {
      console.warn('关闭聊天窗失败', e);
    }
  }

  async function expandToHome() {
    try {
      const next = setActiveSession(loadHistory(), sessionId);
      saveHistory(next);
      window.dispatchEvent(new Event('desktop-history-changed'));
      const { openOrFocusHome } = await import('./windowBridge');
      await openOrFocusHome({ focusSessionId: sessionId });
      // 豆包式：放大进主界面后关掉快捷聊天浮层
      await closeChatWindow();
    } catch (e) {
      console.warn('打开主窗口失败', e);
    }
  }

  return (
    <div
      className={`app${floatChrome ? ' embedded float-chat' : ''}${shell === 'home' ? ' shell-home' : ''}`}
      onDragEnter={onDragEnter}
      onDragOver={(e) => e.preventDefault()}
      onDragLeave={onDragLeave}
      onDrop={onDrop}
    >
      {dragActive && (
        <div className="drop-overlay">
          <div className="drop-overlay-inner">📎 松开以上传文件</div>
        </div>
      )}
      <header
        className="header"
        data-tauri-drag-region={floatChrome ? true : undefined}
      >
        <div className="brand" data-tauri-drag-region={floatChrome ? true : undefined}>
          <div className="logo">
            <img src={avatarBot} alt="" />
          </div>
          <span data-tauri-drag-region={floatChrome ? true : undefined}>Kora</span>
        </div>
        {floatChrome ? (
          <div className="chat-header-actions">
            <button
              type="button"
              className="chat-expand"
              aria-label="在主窗口打开"
              title="在主窗口打开"
              onClick={() => void expandToHome()}
            >
              ↗
            </button>
            <button
              type="button"
              className="chat-close"
              aria-label="关闭"
              onClick={() => void closeChatWindow()}
            >
              ✕
            </button>
          </div>
        ) : shell !== 'home' ? (
          <span className="meta">会话 {sessionId.slice(0, 8)}</span>
        ) : null}
      </header>

      <div className="messages" ref={scrollRef}>
        {messages.length === 0 ? (
          <div className="welcome">
            <div className="logo-big">
              <img src={avatarBot} alt="" />
            </div>
            <h2>{emptyTitle}</h2>
            <p>查天气 · 查车票 · 看新闻 · 订麦当劳 · 叫滴滴</p>
            <div className="suggestions">
              {SUGGESTIONS.map((s) => (
                <button key={s} type="button" onClick={() => send(s, false)}>
                  {s}
                </button>
              ))}
            </div>
          </div>
        ) : (
          <div className="messages-inner">
            {messages.map((m) =>
              m.kind === 'status' ? (
                <div key={m.id} className="msg-status">
                  {renderBody(m)}
                </div>
              ) : (
                <div key={m.id} className={`msg ${m.role}${m.error ? ' error' : ''}`}>
                  <div className="avatar">
                    <img
                      src={m.role === 'user' ? userAvatarSrc : avatarBot}
                      alt=""
                    />
                  </div>
                  <div className="body">{renderBody(m)}</div>
                </div>
              ),
            )}
          </div>
        )}
      </div>

      <div className="composer-area">
        <div className="composer-inner">
          {voiceOrigin && (
            <div className="voice-origin-hint">🎤 语音转文字已完成，发送后机器人将语音回复</div>
          )}
          {pendingAttachment && (
            <div className="image-preview">
              {pendingAttachment.kind === 'image' ? (
                <img src={pendingAttachment.dataUrl} alt="待发送图片" />
              ) : (
                <div className="file-chip">
                  <span>📄</span>
                  <span>{pendingAttachment.fileName}</span>
                </div>
              )}
              <button type="button" onClick={() => setPendingAttachment(null)} aria-label="移除附件">
                ✕
              </button>
            </div>
          )}
          <form className="composer" onSubmit={onSubmit}>
            <input
              ref={fileInputRef}
              type="file"
              accept={ACCEPT_ATTR}
              style={{ display: 'none' }}
              onChange={(e) => {
                pickFile(e.target.files?.[0]);
                e.target.value = '';
              }}
            />
            <button
              type="button"
              className="attach"
              onClick={() => fileInputRef.current?.click()}
              disabled={loading || recording}
              title="发送图片或文件"
              aria-label="发送图片或文件"
            >
              <AttachIcon />
            </button>
            <button
              type="button"
              className={`mic${recording ? ' recording' : ''}`}
              onClick={toggleRecord}
              disabled={loading || transcribing}
              title={recording ? '停止录音' : '语音输入'}
              aria-label={recording ? '停止录音' : '语音输入'}
            >
              {transcribing ? (
                <span className="mic-ellipsis">…</span>
              ) : recording ? (
                <StopIcon />
              ) : (
                <MicIcon />
              )}
            </button>
            <textarea
              value={input}
              onChange={(e) => {
                setInput(e.target.value);
                if (!e.target.value) setVoiceOrigin(false);
              }}
              onKeyDown={onKeyDown}
              onPaste={onPaste}
              placeholder={
                recording ? '正在录音，点击 ⏹ 结束…' : '给 Kora 发消息…'
              }
              rows={1}
              disabled={loading || recording}
            />
            <button
              className="send"
              type="submit"
              disabled={loading || recording || (!input.trim() && !pendingAttachment)}
              aria-label="发送"
            >
              ↑
            </button>
          </form>
          <div className="composer-hint">
            Enter 发送 · Shift + Enter 换行 · 📎 选文件 / 粘贴截图 / 拖拽文件到窗口
          </div>
        </div>
      </div>
    </div>
  );
}

/** Float32 重采样到目标采样率（线性插值）。 */
function resample(input: Float32Array, fromRate: number, toRate: number): Float32Array {
  if (fromRate === toRate) return input;
  const ratio = fromRate / toRate;
  const outLength = Math.round(input.length / ratio);
  const out = new Float32Array(outLength);
  for (let i = 0; i < outLength; i++) {
    const pos = i * ratio;
    const idx = Math.floor(pos);
    const frac = pos - idx;
    const a = input[idx] ?? 0;
    const b = input[idx + 1] ?? a;
    out[i] = a + (b - a) * frac;
  }
  return out;
}

/** Float32 [-1,1] 转 16bit PCM 小端字节流。 */
function toPcm16(samples: Float32Array): Uint8Array<ArrayBuffer> {
  const buffer = new ArrayBuffer(samples.length * 2);
  const view = new DataView(buffer);
  for (let i = 0; i < samples.length; i++) {
    const s = Math.max(-1, Math.min(1, samples[i]));
    view.setInt16(i * 2, s < 0 ? s * 0x8000 : s * 0x7fff, true);
  }
  return new Uint8Array(buffer);
}
