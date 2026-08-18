import { useCallback, useEffect, useRef, useState } from 'react';
import {
  fetchHeritageDetail,
  fetchHeritageFavorites,
  fetchHeritagePage,
  fetchHeritageRecommendations,
  toggleHeritageFavorite,
  type HeritageItem,
  type HeritagePage,
} from '../services/api';

const PAGE_SIZE = 12;

function ImageOrFallback({ item, detail = false }: { item: HeritageItem; detail?: boolean }) {
  const [failed, setFailed] = useState(false);
  if (!item.coverImage || failed) {
    return <div className={`heritage-image-fallback${detail ? ' detail' : ''}`}>{item.name.slice(0, 1)}</div>;
  }
  return <img className={`heritage-image${detail ? ' detail' : ''}`} src={item.coverImage} alt={item.name} onError={() => setFailed(true)} />;
}

function ItemCard({ item, onOpen, onFavorite }: { item: HeritageItem; onOpen: () => void; onFavorite: () => void }) {
  return (
    <article className="heritage-card">
      <button type="button" className="heritage-card-main" onClick={onOpen}>
        <ImageOrFallback item={item} />
        <span className="heritage-card-copy">
          <strong>{item.name}</strong>
          <span>{item.category} · {item.region}</span>
          {item.aliases.length > 0 && <small>{item.aliases.join('、')}</small>}
        </span>
      </button>
      <button type="button" className={`heritage-favorite${item.favorite ? ' active' : ''}`} onClick={onFavorite} aria-label={item.favorite ? '取消收藏' : '收藏'}>
        {item.favorite ? '★' : '☆'}
      </button>
    </article>
  );
}

export default function HeritageView({ initialKeyword = '', embedded = false }: { initialKeyword?: string; embedded?: boolean }) {
  const [keyword, setKeyword] = useState(initialKeyword);
  const [query, setQuery] = useState(initialKeyword.trim());
  const [category, setCategory] = useState('');
  const [region, setRegion] = useState('');
  const [page, setPage] = useState<HeritagePage | null>(null);
  const [recommendations, setRecommendations] = useState<HeritageItem[]>([]);
  const [favorites, setFavorites] = useState<HeritageItem[]>([]);
  const [detail, setDetail] = useState<HeritageItem | null>(null);
  const [loading, setLoading] = useState(true);
  const [detailLoading, setDetailLoading] = useState(false);
  const [error, setError] = useState('');
  const [auxiliaryError, setAuxiliaryError] = useState('');
  const [favoriteBusy, setFavoriteBusy] = useState<Record<string, boolean>>({});
  const debounceRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const pageRequestRef = useRef(0);
  const detailRequestRef = useRef(0);

  const loadPage = useCallback(async (nextPage: number, nextQuery: string, nextCategory: string, nextRegion: string) => {
    const requestId = ++pageRequestRef.current;
    setLoading(true);
    setError('');
    try {
      const result = await fetchHeritagePage({ keyword: nextQuery, category: nextCategory, region: nextRegion, page: nextPage, size: PAGE_SIZE });
      if (requestId === pageRequestRef.current) setPage(result);
    } catch (e) {
      setError(e instanceof Error ? e.message : '非遗目录加载失败');
    } finally {
      if (requestId === pageRequestRef.current) setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadPage(0, query, category, region);
  }, [category, loadPage, query, region]);

  const loadAuxiliary = useCallback(async () => {
    setAuxiliaryError('');
    const [recommendationResult, favoriteResult] = await Promise.allSettled([
      fetchHeritageRecommendations(),
      fetchHeritageFavorites(),
    ]);
    const failures: string[] = [];
    if (recommendationResult.status === 'fulfilled') setRecommendations(recommendationResult.value);
    else failures.push('推荐');
    if (favoriteResult.status === 'fulfilled') setFavorites(favoriteResult.value);
    else failures.push('收藏');
    if (failures.length > 0) setAuxiliaryError(`${failures.join('、')}数据加载失败，请重试。`);
  }, []);

  useEffect(() => {
    void loadAuxiliary();
  }, [loadAuxiliary]);

  useEffect(() => {
    setKeyword(initialKeyword);
    setQuery(initialKeyword.trim());
  }, [initialKeyword]);

  useEffect(() => () => { if (debounceRef.current) clearTimeout(debounceRef.current); }, []);

  const updateKeyword = (value: string) => {
    setKeyword(value);
    if (debounceRef.current) clearTimeout(debounceRef.current);
    debounceRef.current = setTimeout(() => setQuery(value.trim()), 300);
  };

  const closeDetail = () => {
    detailRequestRef.current += 1;
    setDetail(null);
    setDetailLoading(false);
  };

  const openDetail = async (id: string) => {
    const requestId = ++detailRequestRef.current;
    setDetailLoading(true); setError('');
    try {
      const result = await fetchHeritageDetail(id);
      if (requestId === detailRequestRef.current) setDetail(result);
    }
    catch (e) {
      if (requestId === detailRequestRef.current) setError(e instanceof Error ? e.message : '详情加载失败');
    }
    finally { if (requestId === detailRequestRef.current) setDetailLoading(false); }
  };

  const replaceItem = (items: HeritageItem[], updated: HeritageItem) => items.map((item) => item.id === updated.id ? updated : item);
  const changeFavorite = async (item: HeritageItem) => {
    if (favoriteBusy[item.id]) return;
    const previous = item.favorite;
    setFavoriteBusy((current) => ({ ...current, [item.id]: true }));
    setError('');
    try {
      const result = await toggleHeritageFavorite(item.id, !previous);
      const confirmed = result.item ?? { ...item, favorite: result.favorite };
      setPage((current) => current ? { ...current, items: replaceItem(current.items, confirmed) } : current);
      setRecommendations((current) => replaceItem(current, confirmed));
      setFavorites((current) => result.favorite ? (current.some((entry) => entry.id === confirmed.id) ? replaceItem(current, confirmed) : [confirmed, ...current]) : current.filter((entry) => entry.id !== confirmed.id));
      if (detail?.id === confirmed.id) setDetail(confirmed);
    } catch (e) {
      setError(e instanceof Error ? e.message : '收藏操作失败，状态未改变');
    } finally { setFavoriteBusy((current) => { const next = { ...current }; delete next[item.id]; return next; }); }
  };

  const totalPages = page ? Math.max(1, Math.ceil(page.total / page.size)) : 1;
  return (
    <div className="view heritage-view">
      {!embedded && <div className="view-header heritage-header"><div><h2>非遗探索</h2><span className="view-subtitle">从本地非遗目录开始，搜索你感兴趣的文化项目</span></div></div>}
      <div className="heritage-searchbar">
        <input value={keyword} onChange={(e) => updateKeyword(e.target.value)} placeholder="搜索非遗名称或别名" aria-label="搜索非遗名称或别名" />
        <select value={category} onChange={(e) => setCategory(e.target.value)} aria-label="按分类筛选"><option value="">全部分类</option>{(page?.categories ?? []).map((value) => <option key={value} value={value}>{value}</option>)}</select>
        <select value={region} onChange={(e) => setRegion(e.target.value)} aria-label="按地区筛选"><option value="">全部地区</option>{(page?.regions ?? []).map((value) => <option key={value} value={value}>{value}</option>)}</select>
      </div>
      {error && <p className="view-error">{error}</p>}
      {auxiliaryError && <p className="view-error heritage-auxiliary-error">{auxiliaryError} <button type="button" onClick={() => void loadAuxiliary()}>重试</button></p>}
      {recommendations.length > 0 && !query && !category && !region && <section className="heritage-section"><div className="heritage-section-heading"><h3>推荐探索</h3><span>本地目录</span></div><div className="heritage-grid heritage-grid-compact">{recommendations.map((item) => <ItemCard key={item.id} item={item} onOpen={() => void openDetail(item.id)} onFavorite={() => void changeFavorite(item)} />)}</div></section>}
      <section className="heritage-section"><div className="heritage-section-heading"><h3>{query || category || region ? '搜索结果' : '全部项目'}</h3>{page && <span>{page.total} 项</span>}</div>
        {loading && <p className="view-loading">正在加载非遗目录...</p>}
        {!loading && page?.items.length === 0 && <p className="view-empty">没有找到匹配的非遗项目</p>}
        {!loading && page && page.items.length > 0 && <div className="heritage-grid">{page.items.map((item) => <ItemCard key={item.id} item={item} onOpen={() => void openDetail(item.id)} onFavorite={() => void changeFavorite(item)} />)}</div>}
        {page && page.total > page.size && <div className="pagination"><button type="button" disabled={page.page <= 0} onClick={() => void loadPage(page.page - 1, query, category, region)}>上一页</button><span>{page.page + 1} / {totalPages}</span><button type="button" disabled={page.page + 1 >= totalPages} onClick={() => void loadPage(page.page + 1, query, category, region)}>下一页</button></div>}
      </section>
      {favorites.length > 0 && <section className="heritage-section heritage-favorites"><div className="heritage-section-heading"><h3>我的收藏</h3><span>账号同步</span></div><div className="heritage-grid heritage-grid-compact">{favorites.map((item) => <ItemCard key={item.id} item={item} onOpen={() => void openDetail(item.id)} onFavorite={() => void changeFavorite(item)} />)}</div></section>}
      {(detail || detailLoading) && <div className="heritage-detail-backdrop" role="presentation" onClick={closeDetail}><aside className="heritage-detail" role="dialog" aria-modal="true" aria-label="非遗详情" onClick={(e) => e.stopPropagation()}><button type="button" className="heritage-detail-close" onClick={closeDetail} aria-label="关闭详情">×</button>{detailLoading && <p className="view-loading">正在加载详情...</p>}{detail && <><ImageOrFallback item={detail} detail /><div className="heritage-detail-heading"><div><h2>{detail.name}</h2><p>{detail.category} · {detail.region}</p></div><button type="button" className={`heritage-detail-favorite${detail.favorite ? ' active' : ''}`} onClick={() => void changeFavorite(detail)}>{detail.favorite ? '已收藏' : '收藏'}</button></div><dl className="heritage-detail-content">{[['历史沿革', detail.history], ['项目特色', detail.features], ['制作技艺', detail.process], ['文化内涵', detail.culture], ['相关项目', detail.related], ['当代传承', detail.modern]].filter(([, value]) => value).map(([label, value]) => <div key={label}><dt>{label}</dt><dd>{value}</dd></div>)}</dl></>}</aside></div>}
    </div>
  );
}
