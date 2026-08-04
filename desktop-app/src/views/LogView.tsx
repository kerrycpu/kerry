import { useCallback, useEffect, useState } from 'react';
import { fetchRecentTraces, type TraceEntry } from '../services/api';

export default function LogView() {
  const [traces, setTraces] = useState<TraceEntry[]>([]);
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(true);

  const load = useCallback(async () => {
    setLoading(true);
    setError('');
    try {
      setTraces(await fetchRecentTraces(50));
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => { void load(); }, [load]);

  return (
    <div className="view log-view">
      <div className="view-header">
        <h2>📋 调用日志</h2>
        <button type="button" className="btn-sm btn-refresh" onClick={() => void load()}>
          🔄 刷新
        </button>
      </div>

      {loading && <p className="view-loading">加载中…</p>}
      {error && <p className="view-error">{error}</p>}

      {!loading && traces.length === 0 && (
        <p className="view-empty">暂无调用记录。</p>
      )}

      {traces.map((t) => (
        <div key={t.id} className={`log-row${t.status === 'failure' ? ' log-fail' : ''}`}>
          <div className="log-meta">
            <span className={`log-tag log-tag-${t.messageType || 'text'}`}>{t.messageType}</span>
            <span className="log-handler">{t.displayHandler || t.handler || '未知'}</span>
            <span className="log-time">{t.createdAt}</span>
            <span className="log-latency">{(t.totalLatencyMs / 1000).toFixed(1)}s</span>
            {t.status === 'failure' && <span className="log-fail-tag">失败</span>}
          </div>
          <div className="log-msg">{truncate(t.userMessage, 120)}</div>
        </div>
      ))}
    </div>
  );
}

function truncate(text: string, max: number): string {
  if (!text || text.length <= max) return text || '(空)';
  return text.slice(0, max) + '…';
}
