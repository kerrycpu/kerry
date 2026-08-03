/**
 * 悬浮球几何断言（纯 Node，无 tsx/vitest）。
 *
 * 逻辑从 `src/geometry.ts` 内联复制仅用于校验；
 * **以 `desktop-app/src/geometry.ts` 为唯一源 of truth**，改几何时请同步本文件。
 */

const BALL = 64;
const PANEL_W = 380;
const PANEL_H = 560;

function snapToHorizontalEdge(x, y, ballSize, work) {
  const mid = x + ballSize / 2;
  const centerX = work.x + work.width / 2;
  const snappedX = mid < centerX ? work.x : work.x + work.width - ballSize;
  const maxY = work.y + work.height - ballSize;
  const snappedY = Math.min(Math.max(y, work.y), maxY);
  return { x: snappedX, y: snappedY };
}

function expandedBounds(anchor, work) {
  const ballCenterX = anchor.x + BALL / 2;
  const workCenterX = work.x + work.width / 2;
  const panelSide = ballCenterX < workCenterX ? 'right' : 'left';
  const width = BALL + PANEL_W;
  const height = Math.max(BALL, PANEL_H);
  let x = panelSide === 'right' ? anchor.x : anchor.x + BALL - width;
  let y = anchor.y;
  x = Math.min(Math.max(x, work.x), work.x + work.width - width);
  y = Math.min(Math.max(y, work.y), work.y + work.height - height);
  return { x, y, width, height, panelSide };
}

function collapsedBounds(anchor) {
  return { x: anchor.x, y: anchor.y, width: BALL, height: BALL };
}

function assert(cond, msg) {
  if (!cond) {
    console.error('FAIL:', msg);
    process.exit(1);
  }
}

const work = { x: 0, y: 0, width: 1920, height: 1080 };

// 球在左侧 → snap x=0
const leftSnap = snapToHorizontalEdge(100, 200, BALL, work);
assert(leftSnap.x === 0, `left snap x expected 0, got ${leftSnap.x}`);
assert(leftSnap.y === 200, `left snap y expected 200, got ${leftSnap.y}`);

// 球在右侧 → snap x=1920-64
const rightSnap = snapToHorizontalEdge(1500, 300, BALL, work);
assert(rightSnap.x === 1920 - 64, `right snap x expected ${1920 - 64}, got ${rightSnap.x}`);
assert(rightSnap.y === 300, `right snap y expected 300, got ${rightSnap.y}`);

// Y 钳制：超出下沿
const clampY = snapToHorizontalEdge(10, 9999, BALL, work);
assert(clampY.y === 1080 - 64, `clampY expected ${1080 - 64}, got ${clampY.y}`);

// 左半展开 → panelSide==='right'，width=64+380
const leftExpand = expandedBounds({ x: 0, y: 100 }, work);
assert(leftExpand.panelSide === 'right', `left half panelSide expected right, got ${leftExpand.panelSide}`);
assert(leftExpand.width === BALL + PANEL_W, `expanded width expected ${BALL + PANEL_W}, got ${leftExpand.width}`);
assert(leftExpand.height === PANEL_H, `expanded height expected ${PANEL_H}, got ${leftExpand.height}`);

// 右半展开 → panelSide==='left'
const rightExpand = expandedBounds({ x: 1856, y: 100 }, work);
assert(rightExpand.panelSide === 'left', `right half panelSide expected left, got ${rightExpand.panelSide}`);

// 收起矩形
const collapsed = collapsedBounds({ x: 12, y: 34 });
assert(collapsed.width === BALL && collapsed.height === BALL, 'collapsed size');
assert(collapsed.x === 12 && collapsed.y === 34, 'collapsed position');

console.log('geometry ok');
process.exit(0);
