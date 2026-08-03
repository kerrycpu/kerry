/**
 * 悬浮球窗口几何：贴边吸附、半隐藏与聊天窗定位（纯函数，无 Tauri 依赖）。
 *
 * <p>工作区坐标与尺寸单位为逻辑像素。贴边默认半隐藏（露出约一半）。</p>
 */

/** 收起态球边长（逻辑像素） */
export const BALL = 48;

/** 展开聊天面板宽度（逻辑像素） */
export const PANEL_W = 380;

/** 展开聊天面板高度（逻辑像素） */
export const PANEL_H = 560;

/** 独立聊天窗默认宽度（逻辑像素） */
export const CHAT_W = 400;

/** 独立聊天窗默认高度（逻辑像素） */
export const CHAT_H = 640;

/** 球与聊天窗间距（逻辑像素） */
export const CHAT_GAP = 12;

/** 矩形区域 */
export type Rect = { x: number; y: number; width: number; height: number };

/** 二维点 */
export type Point = { x: number; y: number };

/**
 * 将球吸附到工作区最近的左或右边缘，并钳制 Y 使球完整可见。
 *
 * @param x 球当前左上角 X
 * @param y 球当前左上角 Y
 * @param ballSize 球边长
 * @param work 当前显示器工作区
 * @returns 吸附后的左上角坐标
 */
export function snapToHorizontalEdge(
  x: number,
  y: number,
  ballSize: number,
  work: Rect,
): Point {
  const mid = x + ballSize / 2;
  const centerX = work.x + work.width / 2;
  const snappedX = mid < centerX ? work.x : work.x + work.width - ballSize;
  const maxY = work.y + work.height - ballSize;
  const snappedY = Math.min(Math.max(y, work.y), maxY);
  return { x: snappedX, y: snappedY };
}

/**
 * 将球吸附到最近左右边并半隐藏（约一半露在工作区内）。
 *
 * @param x 球当前左上角 X
 * @param y 球当前左上角 Y
 * @param ballSize 球边长
 * @param work 当前显示器工作区
 * @returns 半隐藏后的左上角与所靠侧边
 */
export function dockHalfHide(
  x: number,
  y: number,
  ballSize: number,
  work: Rect,
): Point & { side: 'left' | 'right' } {
  const mid = x + ballSize / 2;
  const centerX = work.x + work.width / 2;
  const side: 'left' | 'right' = mid < centerX ? 'left' : 'right';
  const snappedX =
    side === 'left' ? work.x - ballSize / 2 : work.x + work.width - ballSize / 2;
  const maxY = work.y + work.height - ballSize;
  const snappedY = Math.min(Math.max(y, work.y), maxY);
  return { x: snappedX, y: snappedY, side };
}

/**
 * 判断球是否处于半隐藏（有一部分在工作区外）。
 *
 * @param x 球左上角 X
 * @param ballSize 球边长
 * @param work 工作区
 * @returns true 表示已半藏出屏
 */
export function isHalfHidden(x: number, ballSize: number, work: Rect): boolean {
  return x < work.x - 1 || x + ballSize > work.x + work.width + 1;
}

/**
 * 由球锚点计算展开窗矩形与面板相对球的一侧。
 *
 * <p>球中心在左半屏时面板开在右侧，右半屏时开在左侧；结果钳制在工作区内。</p>
 *
 * @param anchor 收起态球左上角（锚点）
 * @param work 当前显示器工作区
 * @returns 展开窗矩形及 panelSide（面板相对球的方位）
 */
export function expandedBounds(
  anchor: Point,
  work: Rect,
): Rect & { panelSide: 'left' | 'right' } {
  const ballCenterX = anchor.x + BALL / 2;
  const workCenterX = work.x + work.width / 2;
  const panelSide = ballCenterX < workCenterX ? 'right' : 'left';
  const width = BALL + PANEL_W;
  const height = Math.max(BALL, PANEL_H);
  let x = panelSide === 'right' ? anchor.x : anchor.x + BALL - width;
  let y = anchor.y;
  // clamp into work area
  x = Math.min(Math.max(x, work.x), work.x + work.width - width);
  y = Math.min(Math.max(y, work.y), work.y + work.height - height);
  return { x, y, width, height, panelSide };
}

/**
 * 由球锚点计算收起态窗口矩形（BALL×BALL）。
 *
 * @param anchor 球左上角
 * @returns 收起窗矩形
 */
export function collapsedBounds(anchor: Point): Rect {
  return { x: anchor.x, y: anchor.y, width: BALL, height: BALL };
}

/**
 * 计算独立聊天窗应出现的位置：贴在球旁（左半屏开右侧，右半屏开左侧），并钳制进工作区。
 *
 * @param ball 球左上角
 * @param work 工作区
 * @param chatW 聊天窗宽
 * @param chatH 聊天窗高
 * @returns 聊天窗左上角与开在球的哪一侧
 */
export function chatWindowNearBall(
  ball: Point,
  work: Rect,
  chatW: number = CHAT_W,
  chatH: number = CHAT_H,
): Point & { side: 'left' | 'right' } {
  const ballCenterX = ball.x + BALL / 2;
  const workCenterX = work.x + work.width / 2;
  const side: 'left' | 'right' = ballCenterX < workCenterX ? 'right' : 'left';
  let x =
    side === 'right' ? ball.x + BALL + CHAT_GAP : ball.x - chatW - CHAT_GAP;
  let y = ball.y;
  x = Math.min(Math.max(x, work.x), work.x + work.width - chatW);
  y = Math.min(Math.max(y, work.y), work.y + work.height - chatH);
  return { x, y, side };
}
