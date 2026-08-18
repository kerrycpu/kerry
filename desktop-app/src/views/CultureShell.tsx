import { useState } from 'react';
import CultureGraphView from './CultureGraphView';
import HeritageView from './HeritageView';

export default function CultureShell() {
  const [tab, setTab] = useState<'graph' | 'catalog'>('graph');
  const [catalogKeyword, setCatalogKeyword] = useState('');

  return (
    <div className="view culture-shell">
      <div className="view-header">
        <div>
          <h2>文化</h2>
          <span className="view-subtitle">关系图默认打开；目录用来搜索非遗项目</span>
        </div>
        <div className="culture-tabs" role="tablist" aria-label="文化视图">
          <button
            type="button"
            role="tab"
            aria-selected={tab === 'graph'}
            className={tab === 'graph' ? 'active' : ''}
            onClick={() => setTab('graph')}
          >
            文化关系
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={tab === 'catalog'}
            className={tab === 'catalog' ? 'active' : ''}
            onClick={() => setTab('catalog')}
          >
            非遗目录
          </button>
        </div>
      </div>
      {tab === 'graph' ? (
        <CultureGraphView onOpenCatalog={(keyword) => { setCatalogKeyword(keyword); setTab('catalog'); }} />
      ) : (
        <HeritageView initialKeyword={catalogKeyword} embedded />
      )}
    </div>
  );
}
