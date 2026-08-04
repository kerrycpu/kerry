import { useCallback, useEffect, useState } from 'react';
import { fetchStats, type StatsSummary } from '../services/api';

/**
 * 监控仪表盘：请求量、Token、Handler 耗时（纯文字排版，无进度条）。
 */
export default function DashboardView() {
  const [period, setPeriod] = useState<'today' | 'week'>('today');
  const [stats, setStats] = useState<StatsSummary | null>(null);
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(true);

  const load = useCallback(async () => {
    setLoading(true);
    setError('');
    try {
      setStats(await fetchStats(period));
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setLoading(false);
    }
  }, [period]);

  useEffect(() => {
    void load();
  }, [load]);

  const avgMs = stats && stats.requestCount > 0
    ? Math.round(stats.totalLatencyMs / stats.requestCount)
    : 0;

  return (
    <div className="view dashboard-view">
      <div className="view-header">
        <h2>监控仪表盘</h2>
        <div className="period-tabs">
          <button
            type="button"
            className={period === 'today' ? 'active' : ''}
            onClick={() => setPeriod('today')}
          >
            今天
          </button>
          <button
            type="button"
            className={period === 'week' ? 'active' : ''}
            onClick={() => setPeriod('week')}
          >
            近 7 天
          </button>
        </div>
      </div>

      {loading && <p className="view-loading">加载中…</p>}
      {error && <p className="view-error">{error}</p>}

      {!loading && !error && stats && (
        <>
          <div className="stat-grid">
            <div className="stat-card">
              <div className="stat-title">请求数</div>
              <div className="stat-value">{stats.requestCount}</div>
            </div>
            <div className="stat-card">
              <div className="stat-title">Token 消耗</div>
              <div className="stat-value">{stats.totalTokens.toLocaleString()}</div>
            </div>
            <div className="stat-card">
              <div className="stat-title">平均耗时</div>
              <div className="stat-value">
                {(avgMs / 1000).toFixed(1)}
                <span className="stat-unit"> 秒</span>
              </div>
            </div>
          </div>

          <section className="stat-section">
            <h3>Token 明细</h3>
            <dl className="stat-list">
              <div className="stat-row">
                <dt>Prompt</dt>
                <dd>{stats.promptTokens.toLocaleString()}</dd>
              </div>
              <div className="stat-row">
                <dt>Completion</dt>
                <dd>{stats.completionTokens.toLocaleString()}</dd>
              </div>
            </dl>
          </section>

          {stats.byHandler.length > 0 && (
            <section className="stat-section">
              <h3>Handler 请求分布</h3>
              <dl className="stat-list">
                {stats.byHandler.map((h) => (
                  <div key={h.handler} className="stat-row">
                    <dt title={h.handler}>{h.displayName || h.handler}</dt>
                    <dd>
                      <span className="stat-primary">{h.requests} 次</span>
                      <span className="stat-secondary">
                        {(h.avgLatencyMs / 1000).toFixed(1)}s 均耗
                      </span>
                    </dd>
                  </div>
                ))}
              </dl>
            </section>
          )}
        </>
      )}
    </div>
  );
}
