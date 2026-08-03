import {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
  type PointerEvent as ReactPointerEvent,
} from 'react';
import { invoke } from '@tauri-apps/api/core';
import { LogicalSize } from '@tauri-apps/api/dpi';
import { getCurrentWindow } from '@tauri-apps/api/window';
import avatarBot from './assets/avatar-bot.png';
import { BALL, isHalfHidden } from './geometry';
import {
  hideBallHalf,
  openOrFocusChat,
  openOrFocusHome,
  peekBallFully,
  readOuterLogical,
  readWorkArea,
} from './windowBridge';

const DRAG_THRESHOLD_PX = 5;
const OFFLINE_PROBE_MS = 8000;

/**
 * 悬浮球壳：拖动贴边半隐藏；打开聊天后自动半藏到侧边。
 */
export default function BallShell() {
  const [offline, setOffline] = useState(false);
  const dragRef = useRef<{
    startX: number;
    startY: number;
    dragging: boolean;
  } | null>(null);

  const apiBase = useMemo(
    () => import.meta.env.VITE_API_BASE_URL || 'http://127.0.0.1:8080',
    [],
  );

  useEffect(() => {
    const win = getCurrentWindow();
    const size = new LogicalSize(BALL, BALL);
    void (async () => {
      try {
        await win.setShadow(false);
        await win.setMinSize(size);
        await win.setMaxSize(size);
        await win.setSize(size);
      } catch (e) {
        console.warn('锁定球窗尺寸失败', e);
      }
    })();
  }, []);

  useEffect(() => {
    void (async () => {
      try {
        const open = await invoke<boolean>('should_open_home');
        if (open) await openOrFocusHome();
      } catch (e) {
        console.warn('检查 --home 启动参数失败', e);
      }
    })();
  }, []);

  useEffect(() => {
    let cancelled = false;
    const probe = async () => {
      try {
        // 必须打 /api/desktop/**（有 CORS）；根路径 / 会被浏览器拦，误报离线红点
        // 401/200 都算在线，只有网络失败才离线
        await fetch(`${apiBase}/api/desktop/bind/me`, {
          method: 'GET',
          cache: 'no-store',
        });
        if (!cancelled) setOffline(false);
      } catch {
        if (!cancelled) setOffline(true);
      }
    };
    void probe();
    const timer = window.setInterval(probe, OFFLINE_PROBE_MS);
    return () => {
      cancelled = true;
      window.clearInterval(timer);
    };
  }, [apiBase]);

  const snapAfterDrag = useCallback(async () => {
    const win = getCurrentWindow();
    await hideBallHalf(win);
  }, []);

  const onBallPointerDown = useCallback(
    (e: ReactPointerEvent<HTMLDivElement>) => {
      e.preventDefault();
      dragRef.current = {
        startX: e.screenX,
        startY: e.screenY,
        dragging: false,
      };

      const onMove = (ev: PointerEvent) => {
        const state = dragRef.current;
        if (!state || state.dragging) return;
        const dist = Math.hypot(ev.screenX - state.startX, ev.screenY - state.startY);
        if (dist >= DRAG_THRESHOLD_PX) {
          state.dragging = true;
          void (async () => {
            const win = getCurrentWindow();
            const outer = await readOuterLogical(win);
            const work = await readWorkArea(win);
            // 半藏时先完整拉出再拖，避免拖不动
            if (isHalfHidden(outer.x, BALL, work)) {
              await peekBallFully(win);
            }
            await win.startDragging();
          })();
        }
      };

      const onUp = () => {
        window.removeEventListener('pointermove', onMove);
        window.removeEventListener('pointerup', onUp);
        const state = dragRef.current;
        dragRef.current = null;
        if (!state) return;
        if (!state.dragging) {
          void openOrFocusChat().catch((err) => {
            console.error('打开聊天窗失败', err);
          });
        } else {
          window.setTimeout(() => {
            void snapAfterDrag();
          }, 50);
        }
      };

      window.addEventListener('pointermove', onMove);
      window.addEventListener('pointerup', onUp);
    },
    [snapAfterDrag],
  );

  return (
    <div className="shell ball-only">
      <div
        className="ball"
        onPointerDown={onBallPointerDown}
        role="button"
        tabIndex={0}
        aria-label="打开聊天"
        onKeyDown={(e) => {
          if (e.key === 'Enter' || e.key === ' ') {
            e.preventDefault();
            void openOrFocusChat();
          }
        }}
      >
        <img src={avatarBot} alt="" draggable={false} />
        {offline && <span className="dot-offline" title="后端不可达" />}
      </div>
    </div>
  );
}
