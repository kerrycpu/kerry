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

/** 查询指定会话的最新回复（断连回取）。 */
export async function fetchLatestReply(
  sessionId: string,
): Promise<{ reply: string; thinking?: string } | null> {
  const res = await fetch(url(`/api/desktop/chat/latest?sessionId=${encodeURIComponent(sessionId)}`), {
    headers: authHeaders(),
  });
  if (res.status === 404) return null;
  if (!res.ok) throw new Error(`Latest reply HTTP ${res.status}`);
  return (await res.json()) as { reply: string; thinking?: string };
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

export interface DailyStatsBucket {
  date: string;
  requests: number;
  totalLatencyMs: number;
  promptTokens: number;
  completionTokens: number;
  totalTokens: number;
}

export interface StatsSummary {
  requestCount: number;
  totalLatencyMs: number;
  promptTokens: number;
  completionTokens: number;
  totalTokens: number;
  byHandler: HandlerBucket[];
  byDay: DailyStatsBucket[];
}

export interface HandlerBucket {
  handler: string;
  requests: number;
  avgLatencyMs: number;
  displayName: string;
}

export type StatsPeriod = 'today' | 'week' | '30days' | 'month' | 'lastMonth' | 'custom';

export async function fetchStats(period: StatsPeriod, startDate?: string, endDate?: string): Promise<StatsSummary> {
  const params = new URLSearchParams({ period });
  if (startDate) params.set('startDate', startDate);
  if (endDate) params.set('endDate', endDate);
  const res = await fetch(url(`/api/desktop/stats?${params.toString()}`), {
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
  ragEnabled: boolean;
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

export async function fetchRagStatus(): Promise<{ enabled: boolean; available: boolean }> {
  const res = await fetch(url('/api/desktop/settings/rag'), { headers: authHeaders() });
  if (!res.ok) throw new Error(`RAG status HTTP ${res.status}`);
  return res.json() as Promise<{ enabled: boolean; available: boolean }>;
}

export async function setRagEnabled(enabled: boolean): Promise<void> {
  const res = await fetch(url('/api/desktop/settings/rag'), {
    method: 'PUT',
    headers: authHeaders({ 'Content-Type': 'application/json' }),
    body: JSON.stringify({ enabled }),
  });
  if (!res.ok) throw new Error(`RAG toggle HTTP ${res.status}`);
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

export interface CapabilityEntry {
  name: string;
  description: string;
  enabled: boolean;
}

export interface CapabilityInfo {
  tools: (CapabilityEntry & { hasParams: boolean })[];
  skills: (CapabilityEntry & { keywords: string[] })[];
}

export interface CapabilityToggleResult {
  saved: boolean;
  name: string;
  enabled: boolean;
  disabledTools?: string[];
  disabledSkills?: string[];
}

export async function fetchCapabilities(): Promise<CapabilityInfo> {
  const res = await fetch(url('/api/desktop/capabilities'), {
    headers: authHeaders(),
  });
  if (!res.ok) throw new Error(`Capabilities HTTP ${res.status}`);
  return res.json() as Promise<CapabilityInfo>;
}

export async function toggleTool(name: string, enabled: boolean): Promise<CapabilityToggleResult> {
  const res = await fetch(url('/api/desktop/capabilities/tool'), {
    method: 'PUT',
    headers: authHeaders({ 'Content-Type': 'application/json' }),
    body: JSON.stringify({ name, enabled }),
  });
  if (!res.ok) throw new Error(`Toggle tool HTTP ${res.status}`);
  return res.json() as Promise<CapabilityToggleResult>;
}

export async function toggleSkill(name: string, enabled: boolean): Promise<CapabilityToggleResult> {
  const res = await fetch(url('/api/desktop/capabilities/skill'), {
    method: 'PUT',
    headers: authHeaders({ 'Content-Type': 'application/json' }),
    body: JSON.stringify({ name, enabled }),
  });
  if (!res.ok) throw new Error(`Toggle skill HTTP ${res.status}`);
  return res.json() as Promise<CapabilityToggleResult>;
}

export interface HeritageItem {
  id: string;
  name: string;
  aliases: string[];
  category: string;
  region: string;
  coverImage: string;
  history: string;
  features: string;
  process: string;
  culture: string;
  related: string;
  modern: string;
  favorite: boolean;
}

export interface HeritagePage {
  items: HeritageItem[];
  total: number;
  page: number;
  size: number;
  categories: string[];
  regions: string[];
}

export interface HeritageQuery {
  keyword?: string;
  category?: string;
  region?: string;
  page?: number;
  size?: number;
}

async function heritageFetch(path: string, init?: RequestInit): Promise<Response> {
  try {
    return await fetch(url(path), init);
  } catch (error) {
    if (error instanceof TypeError) {
      throw new Error('无法连接后端服务，请先启动 8080 端口的服务');
    }
    throw error;
  }
}

export async function fetchHeritagePage(query: HeritageQuery = {}): Promise<HeritagePage> {
  const params = new URLSearchParams();
  if (query.keyword) params.set('keyword', query.keyword);
  if (query.category) params.set('category', query.category);
  if (query.region) params.set('region', query.region);
  params.set('page', String(query.page ?? 0));
  params.set('size', String(query.size ?? 12));
  const res = await heritageFetch(`/api/desktop/heritage?${params.toString()}`, { headers: authHeaders() });
  if (!res.ok) throw new Error(`Heritage page HTTP ${res.status}`);
  return res.json() as Promise<HeritagePage>;
}

export async function fetchHeritageDetail(id: string): Promise<HeritageItem> {
  const res = await heritageFetch(`/api/desktop/heritage/${encodeURIComponent(id)}`, { headers: authHeaders() });
  if (res.status === 404) throw new Error('未找到该非遗项目');
  if (!res.ok) throw new Error(`Heritage detail HTTP ${res.status}`);
  return res.json() as Promise<HeritageItem>;
}

export async function fetchHeritageRecommendations(limit = 6): Promise<HeritageItem[]> {
  const res = await heritageFetch(`/api/desktop/heritage/recommendations?limit=${limit}`, { headers: authHeaders() });
  if (!res.ok) throw new Error(`Heritage recommendations HTTP ${res.status}`);
  const body = (await res.json()) as { items: HeritageItem[] };
  return body.items;
}

export async function fetchHeritageFavorites(): Promise<HeritageItem[]> {
  const res = await heritageFetch('/api/desktop/heritage/favorites', { headers: authHeaders() });
  if (!res.ok) throw new Error(`Heritage favorites HTTP ${res.status}`);
  const body = (await res.json()) as { items: HeritageItem[] };
  return body.items;
}

export async function toggleHeritageFavorite(id: string, favorite: boolean): Promise<{ favorite: boolean; item?: HeritageItem }> {
  const res = await heritageFetch(`/api/desktop/heritage/${encodeURIComponent(id)}/favorite`, {
    method: favorite ? 'PUT' : 'DELETE',
    headers: authHeaders(),
  });
  if (!res.ok) throw new Error(`Heritage favorite HTTP ${res.status}`);
  if (res.status === 204) return { favorite: false };
  const item = (await res.json()) as HeritageItem;
  return { favorite: item.favorite === true, item };
}

export interface CultureGraphMember {
  id: number;
  medium: string;
  timeLabel: string;
  confidence: 'certain' | 'likely' | 'disputed';
  sourceTitle: string;
  sourceUrl?: string;
  sourceCite?: string;
  note?: string;
}

export interface CultureGraphNode {
  id: string;
  displayName: string;
  kind: string;
  lng: number | null;
  lat: number | null;
  hasChildren: boolean;
  external: boolean;
}

export interface CultureGraphEdge {
  fromId: string;
  toId: string;
  memberCount: number;
  members: CultureGraphMember[];
}

export interface CultureGraphPage {
  parent: { id: string | null; name: string; displayName: string } | null;
  breadcrumbs: { id: string | null; displayName: string }[];
  nodes: CultureGraphNode[];
  edges: CultureGraphEdge[];
}

export async function fetchCultureGraph(parentId?: string): Promise<CultureGraphPage> {
  const params = new URLSearchParams();
  if (parentId) params.set('parentId', parentId);
  const qs = params.toString();
  const res = await heritageFetch(`/api/desktop/culture-graph${qs ? `?${qs}` : ''}`, { headers: authHeaders() });
  if (res.status === 503) throw new Error('图谱暂不可用');
  if (res.status === 404) throw new Error('未找到该层节点');
  if (!res.ok) throw new Error(`Culture graph HTTP ${res.status}`);
  return res.json() as Promise<CultureGraphPage>;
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
