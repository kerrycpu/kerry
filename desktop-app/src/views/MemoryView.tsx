import { useCallback, useEffect, useRef, useState } from 'react';
import {
  clearMemories,
  deleteMemory,
  fetchMemories,
  fetchKnowledgeDocs,
  updateMemory,
  uploadKnowledge,
  deleteKnowledgeDoc,
  type MemoryEntry,
  type KnowledgeDoc,
} from '../services/api';

const PAGE_SIZE = 50;
type Tab = 'profile' | 'workflow' | 'docs';

export default function MemoryView() {
  const [tab, setTab] = useState<Tab>('profile');

  // ── 记忆 ──
  const [entries, setEntries] = useState<MemoryEntry[]>([]);
  const [total, setTotal] = useState(0);
  const [offset, setOffset] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [editingId, setEditingId] = useState<number | null>(null);
  const [editText, setEditText] = useState('');

  // ── 文档 ──
  const [docs, setDocs] = useState<KnowledgeDoc[]>([]);
  const [docsLoading, setDocsLoading] = useState(false);
  const [uploading, setUploading] = useState(false);
  const fileRef = useRef<HTMLInputElement>(null);

  // ── 记忆加载（按 tab 类型过滤） ──
  const loadMemories = useCallback(async (off: number) => {
    setLoading(true);
    setError('');
    try {
      const data = await fetchMemories(off, PAGE_SIZE, tab);
      setEntries(data.entries);
      setTotal(data.total);
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setLoading(false);
    }
  }, [tab]);

  useEffect(() => {
    if (tab === 'docs') return;
    void loadMemories(offset);
  }, [tab, offset, loadMemories]);

  // ── 文档加载 ──
  const loadDocs = useCallback(async () => {
    setDocsLoading(true);
    try { setDocs(await fetchKnowledgeDocs()); }
    catch { /* ignore */ }
    finally { setDocsLoading(false); }
  }, []);

  useEffect(() => {
    if (tab === 'docs') void loadDocs();
  }, [tab, loadDocs]);

  // ── 记忆编辑 ──
  const startEdit = (entry: MemoryEntry) => {
    setEditingId(entry.id);
    setEditText(entry.fact);
  };
  const cancelEdit = () => { setEditingId(null); setEditText(''); };
  const saveEdit = async (entry: MemoryEntry) => {
    if (!editText.trim()) return;
    try {
      await updateMemory(entry.id, editText.trim());
      setEntries((prev) => prev.map((e) => e.id === entry.id ? { ...e, fact: editText.trim() } : e));
      cancelEdit();
    } catch (e) {
      setError(e instanceof Error ? e.message : '保存失败');
    }
  };

  // ── 删除 ──
  const handleDelete = async (id: number) => {
    try {
      await deleteMemory(id);
      setEntries((prev) => prev.filter((e) => e.id !== id));
      setTotal((prev) => prev - 1);
    } catch (e) {
      setError(e instanceof Error ? e.message : '删除失败');
    }
  };

  const handleClear = async (type: string) => {
    if (!window.confirm(`确定清空${type === 'all' ? '全部' : ''}？`)) return;
    try { await clearMemories(type); void loadMemories(0); }
    catch (e) { setError(e instanceof Error ? e.message : '清空失败'); }
  };

  // ── 文档操作 ──
  const handleUpload = async (file: File) => {
    setUploading(true);
    try { await uploadKnowledge(file); void loadDocs(); }
    catch (e) { setError(e instanceof Error ? e.message : '上传失败'); }
    finally { setUploading(false); }
  };
  const handleDeleteDoc = async (docId: string) => {
    if (!window.confirm('确定删除该文档？')) return;
    try { await deleteKnowledgeDoc(docId); setDocs((prev) => prev.filter((d) => d.docId !== docId)); }
    catch (e) { setError(e instanceof Error ? e.message : '删除失败'); }
  };

  const formatTime = (ms: number) => ms ? new Date(ms).toLocaleString('zh-CN') : '未知时间';

  return (
    <div className="view memory-view">
      <div className="view-header">
        <h2>记忆空间</h2>
      </div>

      <div className="tab-bar">
        {(['profile', 'workflow', 'docs'] as Tab[]).map((t) => (
          <button key={t} type="button"
            className={`tab-btn${tab === t ? ' active' : ''}`}
            onClick={() => { setTab(t); setOffset(0); }}>
            {{ profile: '用户画像', workflow: '工作流', docs: '知识文档' }[t]}
          </button>
        ))}
      </div>

      {error && <p className="view-error">{error}</p>}

      {tab !== 'docs' && (
        <>
          <div className="memory-actions">
            <span className="view-subtitle">{total} 条</span>
            <button type="button" className="btn-sm" onClick={() => handleClear(tab)}>清空此分类</button>
            <button type="button" className="btn-sm btn-refresh" onClick={() => loadMemories(offset)}>刷新</button>
          </div>
          {loading && <p className="view-loading">加载中…</p>}
          {!loading && entries.length === 0 && <p className="view-empty">暂无数据</p>}
          {entries.map((entry) => (
            <div key={entry.id} className="memory-card">
              <div className="memory-body">
                <div className="memory-meta">
                  <span className="memory-time">{formatTime(entry.createdAt)}</span>
                </div>
                {editingId === entry.id ? (
                  <div className="memory-edit">
                    <textarea value={editText} onChange={(e) => setEditText(e.target.value)} rows={3} />
                    <div className="memory-edit-actions">
                      <button type="button" className="btn-sm" onClick={() => void saveEdit(entry)}>保存</button>
                      <button type="button" className="btn-sm" onClick={cancelEdit}>取消</button>
                    </div>
                  </div>
                ) : (
                  <p className="memory-fact" onClick={() => startEdit(entry)} title="点击编辑">{entry.fact}</p>
                )}
              </div>
              <button type="button" className="memory-del" onClick={() => void handleDelete(entry.id)}>✕</button>
            </div>
          ))}
          {total > PAGE_SIZE && (
            <div className="pagination">
              <button type="button" disabled={offset === 0} onClick={() => setOffset(Math.max(0, offset - PAGE_SIZE))}>上一页</button>
              <span>{Math.floor(offset / PAGE_SIZE) + 1} / {Math.max(1, Math.ceil(total / PAGE_SIZE))}</span>
              <button type="button" disabled={offset + PAGE_SIZE >= total} onClick={() => setOffset(offset + PAGE_SIZE)}>下一页</button>
            </div>
          )}
        </>
      )}

      {tab === 'docs' && (
        <>
          <div className="memory-actions">
            <button type="button" className="btn-sm" onClick={() => fileRef.current?.click()} disabled={uploading}>
              {uploading ? '上传中…' : '📎 上传文件'}
            </button>
            <button type="button" className="btn-sm btn-refresh" onClick={() => void loadDocs()}>刷新</button>
            <input ref={fileRef} type="file" accept=".pdf,.docx,.txt,.md,.csv,.json"
              style={{ display: 'none' }}
              onChange={(e) => { const f = e.target.files?.[0]; if (f) void handleUpload(f); e.target.value = ''; }} />
          </div>
          {docsLoading && <p className="view-loading">加载中…</p>}
          {!docsLoading && docs.length === 0 && (
            <p className="view-empty">暂无知识文档。上传 PDF/DOCX/TXT 等文件，AI 将能检索其中内容。</p>
          )}
          {docs.map((d) => (
            <div key={d.docId} className="memory-card">
              <div className="memory-body">
                <p className="memory-fact">{d.docName}</p>
              </div>
              <button type="button" className="memory-del" onClick={() => void handleDeleteDoc(d.docId)}>✕</button>
            </div>
          ))}
        </>
      )}
    </div>
  );
}
