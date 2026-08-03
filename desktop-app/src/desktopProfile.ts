import { authHeaders, loadToken } from './desktopAuth';

/** localStorage：资料摘要缓存（跨 home/float 同步） */
export const PROFILE_CACHE_KEY = 'desktop-agent-profile-cache';

/** 同窗内资料变更事件名 */
export const PROFILE_CHANGED_EVENT = 'desktop-profile-changed';

export interface ProfileSnapshot {
  wechatUserIdMasked: string;
  displayName: string;
  hasAvatar: boolean;
  /** 头像变更时递增，强制各窗重新拉图 */
  avatarRevision: number;
}

/**
 * 读取本地缓存的资料摘要。
 *
 * @return 缓存；无或损坏时 null
 */
export function loadProfileCache(): ProfileSnapshot | null {
  try {
    const raw = localStorage.getItem(PROFILE_CACHE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as ProfileSnapshot;
    if (!parsed || typeof parsed.displayName !== 'string') return null;
    return {
      wechatUserIdMasked: parsed.wechatUserIdMasked ?? '',
      displayName: parsed.displayName,
      hasAvatar: Boolean(parsed.hasAvatar),
      avatarRevision: Number(parsed.avatarRevision) || 0,
    };
  } catch {
    return null;
  }
}

/**
 * 写入资料缓存并通知其它窗口/同窗监听者。
 *
 * @param snapshot 摘要
 */
export function saveProfileCache(snapshot: ProfileSnapshot): void {
  try {
    localStorage.setItem(PROFILE_CACHE_KEY, JSON.stringify(snapshot));
  } catch {
    // ignore
  }
  window.dispatchEvent(new Event(PROFILE_CHANGED_EVENT));
}

/**
 * 清除资料缓存（退出绑定时）。
 */
export function clearProfileCache(): void {
  try {
    localStorage.removeItem(PROFILE_CACHE_KEY);
  } catch {
    // ignore
  }
  window.dispatchEvent(new Event(PROFILE_CHANGED_EVENT));
}

/**
 * 从后端拉取 /me 并更新缓存。
 *
 * @param apiBase API 根地址
 * @return 摘要；失败 null
 */
export async function fetchProfile(apiBase: string): Promise<ProfileSnapshot | null> {
  if (!loadToken()) return null;
  try {
    const res = await fetch(`${apiBase}/api/desktop/bind/me`, {
      headers: authHeaders(),
    });
    if (!res.ok) return null;
    const data = (await res.json()) as {
      wechatUserIdMasked?: string;
      displayName?: string;
      hasAvatar?: boolean;
    };
    const prev = loadProfileCache();
    const hasAvatar = Boolean(data.hasAvatar);
    const snapshot: ProfileSnapshot = {
      wechatUserIdMasked: data.wechatUserIdMasked?.trim() || '',
      displayName:
        data.displayName?.trim()
        || data.wechatUserIdMasked?.trim()
        || '已绑定用户',
      hasAvatar,
      avatarRevision:
        hasAvatar && prev?.hasAvatar
          ? prev.avatarRevision
          : hasAvatar
            ? Date.now()
            : 0,
    };
    // 名称变化也要通知；头像从无到有已刷新 revision
    if (
      prev
      && prev.displayName === snapshot.displayName
      && prev.hasAvatar === snapshot.hasAvatar
      && prev.wechatUserIdMasked === snapshot.wechatUserIdMasked
    ) {
      return snapshot;
    }
    saveProfileCache(snapshot);
    return snapshot;
  } catch {
    return null;
  }
}

/**
 * 更新个人资料。
 *
 * @param apiBase API 根
 * @param body 更新字段
 * @return 最新摘要
 */
export async function updateProfile(
  apiBase: string,
  body: { displayName?: string; avatarBase64?: string; clearAvatar?: boolean },
): Promise<ProfileSnapshot> {
  const res = await fetch(`${apiBase}/api/desktop/profile`, {
    // POST：与 bind/logout 一致；PUT 会被旧 CORS（仅 GET/POST）预检拦成 Failed to fetch
    method: 'POST',
    headers: authHeaders({ 'Content-Type': 'application/json' }),
    body: JSON.stringify(body),
  });
  if (!res.ok) {
    if (res.status === 401) {
      throw new Error('登录已失效，请退出后重新绑定微信');
    }
    let msg = `保存失败（HTTP ${res.status}）`;
    try {
      const err = (await res.json()) as { error?: string };
      if (err.error) msg = err.error;
    } catch {
      // ignore
    }
    throw new Error(msg);
  }
  const data = (await res.json()) as {
    wechatUserIdMasked?: string;
    displayName?: string;
    hasAvatar?: boolean;
  };
  const snapshot: ProfileSnapshot = {
    wechatUserIdMasked: data.wechatUserIdMasked?.trim() || '',
    displayName:
      data.displayName?.trim()
      || data.wechatUserIdMasked?.trim()
      || '已绑定用户',
    hasAvatar: Boolean(data.hasAvatar),
    avatarRevision: Date.now(),
  };
  saveProfileCache(snapshot);
  return snapshot;
}

/**
 * 拉取头像并生成 blob URL（调用方负责 revoke）。
 *
 * @param apiBase API 根
 * @param revision 缓存 revision（仅用于缓存破坏，请求不带 query）
 * @return blob URL；无头像或失败时 null
 */
export async function fetchAvatarObjectUrl(
  apiBase: string,
  revision: number,
): Promise<string | null> {
  if (!loadToken()) return null;
  try {
    const res = await fetch(
      `${apiBase}/api/desktop/profile/avatar?r=${encodeURIComponent(String(revision))}`,
      { headers: authHeaders(), cache: 'no-store' },
    );
    if (!res.ok) return null;
    const blob = await res.blob();
    return URL.createObjectURL(blob);
  } catch {
    return null;
  }
}

/**
 * 将图片文件压成边长 ≤ maxEdge 的 JPEG data URL（无 data: 前缀的 base64 由调用方切）。
 *
 * @param file 本地图片
 * @param maxEdge 最长边
 * @return data URL（image/jpeg）
 */
export function compressImageToJpegDataUrl(
  file: File,
  maxEdge = 256,
): Promise<string> {
  return new Promise((resolve, reject) => {
    const url = URL.createObjectURL(file);
    const img = new Image();
    img.onload = () => {
      try {
        const scale = Math.min(1, maxEdge / Math.max(img.width, img.height));
        const w = Math.max(1, Math.round(img.width * scale));
        const h = Math.max(1, Math.round(img.height * scale));
        const canvas = document.createElement('canvas');
        canvas.width = w;
        canvas.height = h;
        const ctx = canvas.getContext('2d');
        if (!ctx) {
          reject(new Error('无法处理图片'));
          return;
        }
        ctx.drawImage(img, 0, 0, w, h);
        resolve(canvas.toDataURL('image/jpeg', 0.88));
      } catch (e) {
        reject(e instanceof Error ? e : new Error('压缩失败'));
      } finally {
        URL.revokeObjectURL(url);
      }
    };
    img.onerror = () => {
      URL.revokeObjectURL(url);
      reject(new Error('无法读取图片'));
    };
    img.src = url;
  });
}
