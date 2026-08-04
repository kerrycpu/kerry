import { authHeaders, clearToken } from '../desktopAuth';
import type { ChatMessage } from '../chatTypes';

const AUDIO_EXT = /\.(mp3|wav|m4a|aac|ogg)$/i;

/** 后端根地址（浏览器与 Tauri 默认都打 8080；可用 VITE_API_BASE_URL 覆盖） */
export function apiBase(): string {
  const fromEnv = import.meta.env.VITE_API_BASE_URL;
  if (fromEnv != null && fromEnv.trim() !== '') {
    return fromEnv.replace(/\/$/, '');
  }
  return 'http://127.0.0.1:8080';
}


function url(path: string): string {
  return `${apiBase()}${path}`;
}

// ── 聊天 ──

export interface StreamChatParams {
  sessionId: string;
  message: string;
  viaVoice: boolean;
  imageBase64?: string;
  fileName?: string;
  fileBase64?: string;
}

/** SSE 流式聊天：返回 ReadableStream 供调用方逐行解析 NDJSON。 */
export async function streamChat(
  params: StreamChatParams,
): Promise<{ ok: boolean; status: number; body: ReadableStream<Uint8Array> | null }> {
  const res = await fetch(url('/api/desktop/chat/stream'), {
    method: 'POST',
    headers: authHeaders({ 'Content-Type': 'application/json' }),
    body: JSON.stringify(params),
  });
  return { ok: res.ok, status: res.status, body: res.body };
}

// ── 语音 ──

export async function speechToText(pcm: Uint8Array): Promise<string | null> {
  const res = await fetch(url('/api/desktop/asr'), {
    method: 'POST',
    headers: authHeaders({ 'Content-Type': 'application/octet-stream' }),
    body: pcm.buffer as ArrayBuffer,
  });
  if (!res.ok) throw new Error(`ASR HTTP ${res.status}`);
  const data = (await res.json()) as { text?: string };
  return data.text ?? null;
}

export async function textToSpeech(text: string): Promise<Blob> {
  const res = await fetch(url('/api/desktop/tts'), {
    method: 'POST',
    headers: authHeaders({ 'Content-Type': 'application/json' }),
    body: JSON.stringify({ text }),
  });
  if (!res.ok) throw new Error(`TTS HTTP ${res.status}`);
  return res.blob();
}

// ── 日志（最近调用记录） ──

export interface TraceEntry {
  id: number;
  userMessage: string;
  messageType: string;
  handler: string;
  status: string;
  totalLatencyMs: number;
  createdAt: string;
  displayHandler: string;
}

export async function fetchRecentTraces(limit = 30): Promise<TraceEntry[]> {
  const res = await fetch(url(`/api/desktop/stats/recent?limit=${limit}`), {
    headers: authHeaders(),
  });
  if (!res.ok) throw new Error(`Traces HTTP ${res.status}`);
  const body = (await res.json()) as { traces: TraceEntry[] };
  return body.traces;
}

// ── 仪表盘 ──

export interface StatsSummary {
  requestCount: number;
  totalLatencyMs: number;
  promptTokens: number;
  completionTokens: number;
  totalTokens: number;
  byHandler: HandlerBucket[];
}

export interface HandlerBucket {
  handler: string;
  requests: number;
  avgLatencyMs: number;
  displayName: string;
}

export async function fetchStats(period: 'today' | 'week'): Promise<StatsSummary> {
  const res = await fetch(url(`/api/desktop/stats?period=${period}`), {
    headers: authHeaders(),
  });
  if (!res.ok) throw new Error(`Stats HTTP ${res.status}`);
  return res.json() as Promise<StatsSummary>;
}

// ── 知识库（RAG 文档） ──

export interface KnowledgeDoc {
  docId: string;
  docName: string;
}

export async function fetchKnowledgeDocs(): Promise<KnowledgeDoc[]> {
  const res = await fetch(url('/api/desktop/knowledge/docs'), {
    headers: authHeaders(),
  });
  if (!res.ok) throw new Error(`Knowledge docs HTTP ${res.status}`);
  const body = (await res.json()) as { docs: KnowledgeDoc[] };
  return body.docs;
}

export async function uploadKnowledge(file: File): Promise<number> {
  const form = new FormData();
  form.append('file', file);
  const res = await fetch(url('/api/desktop/knowledge/upload'), {
    method: 'POST',
    headers: authHeaders(),
    body: form,
  });
  if (!res.ok) throw new Error(`Upload HTTP ${res.status}`);
  const body = (await res.json()) as { chunks: number };
  return body.chunks;
}

export async function deleteKnowledgeDoc(docId: string): Promise<boolean> {
  const res = await fetch(url(`/api/desktop/knowledge/docs/${encodeURIComponent(docId)}`), {
    method: 'DELETE',
    headers: authHeaders(),
  });
  if (res.status === 404) return false;
  if (!res.ok) throw new Error(`Knowledge delete HTTP ${res.status}`);
  return true;
}

// ── 长期记忆 ──

export interface MemoryEntry {
  id: number;
  fact: string;
  type: string;
  createdAt: number; // epoch millis, 0 if unknown
}

export async function fetchMemories(
  offset = 0,
  limit = 50,
  type?: string,
): Promise<{ entries: MemoryEntry[]; total: number }> {
  let path = `/api/desktop/memory?offset=${offset}&limit=${limit}`;
  if (type) path += `&type=${encodeURIComponent(type)}`;
  const res = await fetch(url(path), { headers: authHeaders() });
  if (!res.ok) throw new Error(`Memory HTTP ${res.status}`);
  return res.json() as Promise<{ entries: MemoryEntry[]; total: number }>;
}

export async function updateMemory(id: number, fact: string): Promise<boolean> {
  const res = await fetch(url(`/api/desktop/memory/${id}`), {
    method: 'PUT',
    headers: authHeaders({ 'Content-Type': 'application/json' }),
    body: JSON.stringify({ fact }),
  });
  if (res.status === 404) return false;
  if (!res.ok) throw new Error(`Memory update HTTP ${res.status}`);
  return true;
}

export async function deleteMemory(id: number): Promise<boolean> {
  const res = await fetch(url(`/api/desktop/memory/${id}`), {
    method: 'DELETE',
    headers: authHeaders(),
  });
  if (res.status === 404) return false;
  if (!res.ok) throw new Error(`Memory delete HTTP ${res.status}`);
  return true;
}

export async function clearMemories(type?: string): Promise<number> {
  const t = type || 'all';
  const res = await fetch(url(`/api/desktop/memory?type=${encodeURIComponent(t)}`), {
    method: 'DELETE',
    headers: authHeaders(),
  });
  if (!res.ok) throw new Error(`Memory clear HTTP ${res.status}`);
  const body = (await res.json()) as { deleted: number };
  return body.deleted;
}

// ── 模型配置 ──

export interface ModelConfig {
  text: { model: string; apiUrl: string; enableThinking: boolean; hasApiKey: boolean };
  vision: { model: string; apiUrl: string; enableThinking: boolean; hasApiKey: boolean };
  version: string;
}

export async function fetchModelConfig(): Promise<ModelConfig> {
  const res = await fetch(url('/api/desktop/settings/model'), {
    headers: authHeaders(),
  });
  if (!res.ok) throw new Error(`Settings HTTP ${res.status}`);
  return res.json() as Promise<ModelConfig>;
}

export interface ModelPrefsUpdate {
  text?: { model?: string; apiUrl?: string; apiKey?: string; enableThinking?: boolean };
  vision?: { model?: string; apiUrl?: string; apiKey?: string; enableThinking?: boolean };
}

export async function updateModelConfig(prefs: ModelPrefsUpdate): Promise<void> {
  const res = await fetch(url('/api/desktop/settings/model'), {
    method: 'PUT',
    headers: authHeaders({ 'Content-Type': 'application/json' }),
    body: JSON.stringify(prefs),
  });
  if (!res.ok) throw new Error(`Model update HTTP ${res.status}`);
}

// ── SSE 事件 ──

export interface StreamEvent {
  type: 'thinking' | 'delta' | 'done' | 'error' | 'image' | 'file' | 'status';
  message?: string;
  content?: string;
}

/** 解析一行 NDJSON */
export function parseStreamLine(line: string): StreamEvent | null {
  if (!line.trim()) return null;
  try {
    return JSON.parse(line) as StreamEvent;
  } catch {
    return null;
  }
}

// ── 能力总览 ──

export interface CapabilityInfo {
  tools: { name: string; description: string; hasParams: boolean }[];
  skills: { name: string; description: string; keywords: string[] }[];
}

export async function fetchCapabilities(): Promise<CapabilityInfo> {
  const res = await fetch(url('/api/desktop/capabilities'), {
    headers: authHeaders(),
  });
  if (!res.ok) throw new Error(`Capabilities HTTP ${res.status}`);
  return res.json() as Promise<CapabilityInfo>;
}

// ── 本地认证 ──

/** 清除本地 token（供设置页解绑使用） */
export function clearLocalAuth(): void {
  clearToken();
}

/** 生成或读取设备 ID（持久化到 localStorage） */
export function getDeviceId(): string {
  const key = 'kora-device-id';
  try {
    let id = localStorage.getItem(key);
    if (!id) {
      id = 'dev-' + crypto.randomUUID().slice(0, 8);
      localStorage.setItem(key, id);
    }
    return id;
  } catch {
    return 'dev-unknown';
  }
}

// ── 工具 ──

export function mimeOf(fileName: string): string {
  const ext = fileName.split('.').pop()?.toLowerCase() ?? '';
  const map: Record<string, string> = {
    png: 'image/png', jpg: 'image/jpeg', jpeg: 'image/jpeg',
    gif: 'image/gif', webp: 'image/webp',
    mp3: 'audio/mpeg', wav: 'audio/wav', m4a: 'audio/mp4',
    aac: 'audio/aac', ogg: 'audio/ogg',
    pdf: 'application/pdf', txt: 'text/plain', md: 'text/markdown',
    json: 'application/json',
  };
  return map[ext] ?? 'application/octet-stream';
}

export function isAudioFile(name: string): boolean {
  return AUDIO_EXT.test(name);
}
