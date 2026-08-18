import { useCallback, useEffect, useMemo, useState } from 'react';
import {
  fetchCultureGraph,
  type CultureGraphEdge,
  type CultureGraphNode,
  type CultureGraphPage,
} from '../services/api';

const WIDTH = 800;
const HEIGHT = 560;
const PAD = 56;

function confidenceLabel(value: string): string {
  if (value === 'certain') return '确定';
  if (value === 'likely') return '可能';
  if (value === 'disputed') return '有争议';
  return value;
}

function project(nodes: CultureGraphNode[]): Record<string, { x: number; y: number }> {
  const withCoords = nodes.filter((node) => node.lng != null && node.lat != null);
  const result: Record<string, { x: number; y: number }> = {};
  if (withCoords.length === 0) {
    nodes.forEach((node, index) => {
      const col = index % 4;
      const row = Math.floor(index / 4);
      result[node.id] = { x: PAD + col * 180, y: PAD + row * 140 };
    });
    return result;
  }
  const lngs = withCoords.map((node) => node.lng as number);
  const lats = withCoords.map((node) => node.lat as number);
  const minLng = Math.min(...lngs);
  const maxLng = Math.max(...lngs);
  const minLat = Math.min(...lats);
  const maxLat = Math.max(...lats);
  const spanLng = Math.max(maxLng - minLng, 1);
  const spanLat = Math.max(maxLat - minLat, 1);
  nodes.forEach((node, index) => {
    if (node.lng == null || node.lat == null) {
      result[node.id] = { x: PAD + (index % 4) * 180, y: HEIGHT - PAD };
      return;
    }
    result[node.id] = {
      x: PAD + ((node.lng - minLng) / spanLng) * (WIDTH - PAD * 2),
      y: PAD + ((maxLat - node.lat) / spanLat) * (HEIGHT - PAD * 2),
    };
  });
  return result;
}

export default function CultureGraphView({ onOpenCatalog }: { onOpenCatalog: (keyword: string) => void }) {
  const [parentId, setParentId] = useState<string | undefined>(undefined);
  const [page, setPage] = useState<CultureGraphPage | null>(null);
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(true);
  const [selectedEdge, setSelectedEdge] = useState<CultureGraphEdge | null>(null);
  const [selectedNode, setSelectedNode] = useState<CultureGraphNode | null>(null);

  const load = useCallback(async (nextParent?: string) => {
    setLoading(true);
    setError('');
    setSelectedEdge(null);
    setSelectedNode(null);
    try {
      const result = await fetchCultureGraph(nextParent);
      setPage(result);
    } catch (e) {
      setPage(null);
      setError(e instanceof Error ? e.message : '图谱加载失败');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void load(parentId);
  }, [load, parentId]);

  const positions = useMemo(() => project(page?.nodes ?? []), [page]);

  return (
    <div className="culture-graph">
      {page && page.breadcrumbs.length > 0 && (
        <nav className="culture-graph-crumbs" aria-label="图谱层级">
          {page.breadcrumbs.map((crumb, index) => (
            <span key={`${crumb.id ?? 'world'}-${index}`}>
              {index > 0 && <span className="culture-graph-crumb-sep"> / </span>}
              <button
                type="button"
                className="culture-graph-crumb"
                onClick={() => setParentId(crumb.id ?? undefined)}
              >
                {crumb.displayName}
              </button>
            </span>
          ))}
        </nav>
      )}
      {loading && <p className="view-loading">正在加载文化关系图...</p>}
      {error && <p className="view-error">{error}</p>}
      {!loading && !error && page && page.edges.length === 0 && (
        <p className="view-empty">这一层还没有有出处的传播关系</p>
      )}
      {!loading && !error && page && (
        <div className="culture-graph-body">
          <svg className="culture-graph-canvas" viewBox={`0 0 ${WIDTH} ${HEIGHT}`} role="img" aria-label="文化关系图">
            {page.edges.map((edge) => {
              const from = positions[edge.fromId];
              const to = positions[edge.toId];
              if (!from || !to) return null;
              const active = selectedEdge?.fromId === edge.fromId && selectedEdge?.toId === edge.toId;
              return (
                <line
                  key={`${edge.fromId}-${edge.toId}`}
                  x1={from.x}
                  y1={from.y}
                  x2={to.x}
                  y2={to.y}
                  className={`culture-graph-edge${active ? ' active' : ''}`}
                  onClick={() => { setSelectedEdge(edge); setSelectedNode(null); }}
                />
              );
            })}
            {page.nodes.map((node) => {
              const pos = positions[node.id];
              if (!pos) return null;
              return (
                <g
                  key={node.id}
                  className={`culture-graph-node${node.external ? ' external' : ''}${selectedNode?.id === node.id ? ' selected' : ''}`}
                  transform={`translate(${pos.x},${pos.y})`}
                  onClick={() => { setSelectedNode(node); setSelectedEdge(null); }}
                  onDoubleClick={() => {
                    if (node.hasChildren && !node.external) setParentId(node.id);
                  }}
                >
                  <circle r={node.external ? 14 : 18} />
                  <text y={32} textAnchor="middle">{node.displayName}</text>
                </g>
              );
            })}
          </svg>
          <aside className="culture-graph-panel">
            {selectedEdge && (
              <>
                <h3>传播关系</h3>
                {selectedEdge.members.map((member) => (
                  <article key={member.id} className="culture-graph-member">
                    <strong>{member.medium}</strong>
                    <p>{member.timeLabel} · {confidenceLabel(member.confidence)}</p>
                    <p>
                      出处：{member.sourceUrl
                        ? <a href={member.sourceUrl} target="_blank" rel="noreferrer">{member.sourceTitle}</a>
                        : member.sourceTitle}
                    </p>
                    {member.sourceCite && <p>{member.sourceCite}</p>}
                    {member.note && <p>{member.note}</p>}
                  </article>
                ))}
              </>
            )}
            {selectedNode && (
              <>
                <h3>{selectedNode.displayName}</h3>
                <p>{selectedNode.kind === 'region' ? '文化区' : '文明圈'}{selectedNode.external ? ' · 邻邦' : ''}</p>
                <button type="button" className="culture-graph-open-catalog" onClick={() => onOpenCatalog(selectedNode.displayName)}>
                  查看相关非遗
                </button>
                {selectedNode.hasChildren && !selectedNode.external && (
                  <button type="button" className="culture-graph-open-catalog" onClick={() => setParentId(selectedNode.id)}>
                    进入这一层
                  </button>
                )}
              </>
            )}
            {!selectedEdge && !selectedNode && <p className="culture-graph-hint">单击边看出处，双击文明进入内部。</p>}
          </aside>
        </div>
      )}
    </div>
  );
}
