interface Props {
  active: string;
  onNavigate: (view: string) => void;
}

const NAV = [
  { id: 'chat', label: '聊天' },
  { id: 'dashboard', label: '仪表盘' },
  { id: 'logs', label: '调用日志' },
  { id: 'memory', label: '记忆空间' },
  { id: 'culture', label: '文化' },
  { id: 'capabilities', label: '能力总览' },
  { id: 'settings', label: '设置' },
];

/**
 * 侧栏导航：纯文字，无装饰图标。
 */
export default function Sidebar({ active, onNavigate }: Props) {
  return (
    <nav className="home-nav-links" aria-label="主导航">
      {NAV.map((item) => (
        <button
          key={item.id}
          type="button"
          className={`home-nav-link${active === item.id ? ' active' : ''}`}
          onClick={() => onNavigate(item.id)}
        >
          {item.label}
        </button>
      ))}
    </nav>
  );
}
