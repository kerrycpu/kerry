import { useCallback, useEffect, useState } from 'react';
import { fetchCapabilities, type CapabilityInfo } from '../services/api';

export default function CapabilityView() {
  const [data, setData] = useState<CapabilityInfo | null>(null);
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(true);

  const load = useCallback(async () => {
    setLoading(true);
    setError('');
    try {
      setData(await fetchCapabilities());
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => { void load(); }, [load]);

  return (
    <div className="view capability-view">
      <div className="view-header">
        <h2>能力总览</h2>
      </div>

      {loading && <p className="view-loading">加载中…</p>}
      {error && <p className="view-error">{error}</p>}

      {data && !loading && (
        <>
          <section className="settings-section">
            <h3>工具 ({data.tools.length})</h3>
            <p className="settings-hint">LLM 可调用的 Function Calling 工具，根据用户问题自动匹配。</p>
            <div className="capability-grid">
              {data.tools.map((t) => (
                <div key={t.name} className="capability-card">
                  <div className="capability-name">{t.name}</div>
                  <div className="capability-desc">{t.description}</div>
                  {t.hasParams && <span className="capability-tag">有参数</span>}
                </div>
              ))}
            </div>
          </section>

          <section className="settings-section">
            <h3>技能 ({data.skills.length})</h3>
            <p className="settings-hint">预定义的多步骤工作流，通过语义匹配触发。</p>
            <div className="capability-grid">
              {data.skills.map((s) => (
                <div key={s.name} className="capability-card">
                  <div className="capability-name">{s.name}</div>
                  <div className="capability-desc">{s.description}</div>
                  {s.keywords.length > 0 && (
                    <div className="capability-keywords">
                      {s.keywords.map((k) => (
                        <span key={k} className="capability-tag keyword">{k}</span>
                      ))}
                    </div>
                  )}
                </div>
              ))}
            </div>
          </section>
        </>
      )}
    </div>
  );
}
