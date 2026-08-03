import { LogicalPosition } from '@tauri-apps/api/dpi';
import { WebviewWindow } from '@tauri-apps/api/webviewWindow';
import {
  currentMonitor,
  getCurrentWindow,
  primaryMonitor,
} from '@tauri-apps/api/window';
import { FOCUS_SESSION_KEY } from './chatHistory';
import {
  BALL,
  CHAT_H,
  CHAT_W,
  chatWindowNearBall,
  dockHalfHide,
  snapToHorizontalEdge,
  type Point,
  type Rect,
} from './geometry';

/** 独立聊天窗 label */
export const CHAT_LABEL = 'chat';

/** 主壳 Home 窗 label */
export const HOME_LABEL = 'home';

const CREATE_TIMEOUT_MS = 8000;

type TauriWindow = ReturnType<typeof getCurrentWindow>;

/**
 * 读取当前窗所在显示器的逻辑像素工作区。
 *
 * @param win 当前 Tauri 窗口
 * @returns 工作区矩形
 */
export async function readWorkArea(win: TauriWindow): Promise<Rect> {
  const scale = await win.scaleFactor();
  const monitor = (await currentMonitor()) ?? (await primaryMonitor());
  if (!monitor) {
    return { x: 0, y: 0, width: 1920, height: 1080 };
  }
  const { position, size } = monitor.workArea;
  return {
    x: position.x / scale,
    y: position.y / scale,
    width: size.width / scale,
    height: size.height / scale,
  };
}

/**
 * 读取窗口外框左上角（逻辑像素）。
 *
 * @param win 当前 Tauri 窗口
 * @returns 逻辑坐标
 */
export async function readOuterLogical(win: TauriWindow): Promise<Point> {
  const scale = await win.scaleFactor();
  const pos = await win.outerPosition();
  return { x: pos.x / scale, y: pos.y / scale };
}

/**
 * 球完整露出贴边（拖动前/开聊天定位前用）。
 *
 * @param win 球窗
 */
export async function peekBallFully(win: TauriWindow): Promise<void> {
  const outer = await readOuterLogical(win);
  const work = await readWorkArea(win);
  const snapped = snapToHorizontalEdge(outer.x, outer.y, BALL, work);
  await win.setPosition(new LogicalPosition(snapped.x, snapped.y));
}

/**
 * 球贴边半隐藏。
 *
 * @param win 球窗
 */
export async function hideBallHalf(win: TauriWindow): Promise<void> {
  const outer = await readOuterLogical(win);
  const work = await readWorkArea(win);
  const docked = dockHalfHide(outer.x, outer.y, BALL, work);
  await win.setPosition(new LogicalPosition(docked.x, docked.y));
}

/**
 * 将聊天窗移动到球旁边。
 *
 * @param chat 聊天窗
 * @param ballWin 球窗
 */
async function placeChatNearBall(chat: WebviewWindow, ballWin: TauriWindow): Promise<void> {
  const ball = await readOuterLogical(ballWin);
  const work = await readWorkArea(ballWin);
  const pos = chatWindowNearBall(ball, work, CHAT_W, CHAT_H);
  await chat.setPosition(new LogicalPosition(pos.x, pos.y));
}

/**
 * 等待 WebviewWindow 创建完成或失败。
 *
 * @param win 待创建的 Webview 窗口
 */
async function waitCreated(win: WebviewWindow): Promise<void> {
  await new Promise<void>((resolve, reject) => {
    const t = window.setTimeout(() => reject(new Error('创建窗口超时')), CREATE_TIMEOUT_MS);
    void win.once('tauri://created', () => {
      window.clearTimeout(t);
      resolve();
    });
    void win.once('tauri://error', (e) => {
      window.clearTimeout(t);
      reject(e);
    });
  });
}

/**
 * 打开或聚焦独立聊天窗；打开后球半隐藏到侧边。
 */
export async function openOrFocusChat(): Promise<void> {
  const ballWin = getCurrentWindow();
  // 先完整露出，便于按球位置排聊天窗
  await peekBallFully(ballWin);

  const existing = await WebviewWindow.getByLabel(CHAT_LABEL);
  if (existing) {
    await placeChatNearBall(existing, ballWin);
    await existing.unminimize();
    await existing.show();
    await existing.setFocus();
    await hideBallHalf(ballWin);
    return;
  }

  const ball = await readOuterLogical(ballWin);
  const work = await readWorkArea(ballWin);
  const pos = chatWindowNearBall(ball, work, CHAT_W, CHAT_H);

  const chat = new WebviewWindow(CHAT_LABEL, {
    title: 'Kora',
    url: '/?view=chat',
    width: CHAT_W,
    height: CHAT_H,
    minWidth: 320,
    minHeight: 420,
    x: Math.round(pos.x),
    y: Math.round(pos.y),
    resizable: true,
    decorations: false,
    transparent: true,
    shadow: false,
    alwaysOnTop: true,
    skipTaskbar: false,
    focus: true,
    visible: true,
    dragDropEnabled: false,
  });

  await waitCreated(chat);
  await placeChatNearBall(chat, ballWin);
  await chat.setFocus();
  await hideBallHalf(ballWin);
}

/**
 * 打开或聚焦主壳 Home 窗；可选写入待聚焦会话 id。
 *
 * @param opts.focusSessionId 若提供，写入 localStorage 并在 URL 带上 session 参数
 */
export async function openOrFocusHome(opts?: { focusSessionId?: string }): Promise<void> {
  // 须在 early-return 前写入，已打开的 home webview 靠 storage 事件消费
  if (opts?.focusSessionId) {
    localStorage.setItem(FOCUS_SESSION_KEY, opts.focusSessionId);
  }
  const existing = await WebviewWindow.getByLabel(HOME_LABEL);
  if (existing) {
    await existing.unminimize();
    await existing.show();
    await existing.setFocus();
    return;
  }
  const q = opts?.focusSessionId
    ? `/?view=home&session=${encodeURIComponent(opts.focusSessionId)}`
    : '/?view=home';
  const home = new WebviewWindow(HOME_LABEL, {
    title: 'Kora',
    url: q,
    width: 1100,
    height: 720,
    minWidth: 800,
    minHeight: 560,
    resizable: true,
    decorations: true,
    transparent: false,
    alwaysOnTop: false,
    skipTaskbar: false,
    focus: true,
    visible: true,
    dragDropEnabled: false,
  });
  await waitCreated(home);
}
