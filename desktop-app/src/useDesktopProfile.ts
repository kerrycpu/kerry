import { useCallback, useEffect, useState } from 'react';
import { TOKEN_KEY, loadToken } from './desktopAuth';
import {
  PROFILE_CACHE_KEY,
  PROFILE_CHANGED_EVENT,
  fetchAvatarObjectUrl,
  fetchProfile,
  loadProfileCache,
  type ProfileSnapshot,
} from './desktopProfile';

/**
 * 订阅桌面个人资料与头像 blob URL（home / float 共用）。
 *
 * @param apiBase 后端根地址
 * @return profile、avatarUrl、手动 refresh
 */
export function useDesktopProfile(apiBase: string) {
  const [profile, setProfile] = useState<ProfileSnapshot | null>(() => loadProfileCache());
  const [avatarUrl, setAvatarUrl] = useState<string | null>(null);

  const refresh = useCallback(async () => {
    if (!loadToken()) {
      setProfile(null);
      setAvatarUrl((prev) => {
        if (prev) URL.revokeObjectURL(prev);
        return null;
      });
      return;
    }
    const snap = (await fetchProfile(apiBase)) ?? loadProfileCache();
    setProfile(snap);
    setAvatarUrl((prev) => {
      if (prev) URL.revokeObjectURL(prev);
      return null;
    });
    if (snap?.hasAvatar) {
      const url = await fetchAvatarObjectUrl(apiBase, snap.avatarRevision);
      setAvatarUrl((prev) => {
        if (prev) URL.revokeObjectURL(prev);
        return url;
      });
    }
  }, [apiBase]);

  useEffect(() => {
    void refresh();
    const onChange = () => {
      void refresh();
    };
    const onStorage = (e: StorageEvent) => {
      if (e.key === PROFILE_CACHE_KEY || e.key === TOKEN_KEY) {
        void refresh();
      }
    };
    window.addEventListener(PROFILE_CHANGED_EVENT, onChange);
    window.addEventListener('storage', onStorage);
    return () => {
      window.removeEventListener(PROFILE_CHANGED_EVENT, onChange);
      window.removeEventListener('storage', onStorage);
      setAvatarUrl((prev) => {
        if (prev) URL.revokeObjectURL(prev);
        return null;
      });
    };
  }, [refresh]);

  return { profile, avatarUrl, setProfile, refresh };
}
