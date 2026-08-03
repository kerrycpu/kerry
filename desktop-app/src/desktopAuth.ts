/** localStorage 键：桌面扫码绑定后的长期 desktopToken。 */
export const TOKEN_KEY = 'desktop-agent-auth-token';

/**
 * 读取已保存的 desktopToken。
 *
 * @return token；未绑定或不可读时为 null
 */
export function loadToken(): string | null {
  try {
    const value = localStorage.getItem(TOKEN_KEY);
    if (!value || !value.trim()) return null;
    return value.trim();
  } catch {
    return null;
  }
}

/**
 * 持久化 desktopToken。
 *
 * @param token 绑定成功后颁发的凭证
 */
export function saveToken(token: string): void {
  const trimmed = token.trim();
  if (!trimmed) return;
  try {
    localStorage.setItem(TOKEN_KEY, trimmed);
  } catch {
    // ignore quota / private mode
  }
}

/**
 * 清除本地 desktopToken（退出绑定）。
 */
export function clearToken(): void {
  try {
    localStorage.removeItem(TOKEN_KEY);
  } catch {
    // ignore
  }
}

/**
 * 构造带 Bearer 的请求头；无 token 时不附加 Authorization。
 *
 * @param extra 额外头（如 Content-Type）
 * @return 合并后的 headers
 */
export function authHeaders(extra?: HeadersInit): HeadersInit {
  const headers = new Headers(extra);
  const token = loadToken();
  if (token) {
    headers.set('Authorization', `Bearer ${token}`);
  }
  return headers;
}
