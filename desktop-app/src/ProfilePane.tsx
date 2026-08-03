import { FormEvent, useEffect, useRef, useState } from 'react';
import avatarUser from './assets/avatar-user.png';
import {
  compressImageToJpegDataUrl,
  fetchAvatarObjectUrl,
  fetchProfile,
  type ProfileSnapshot,
  updateProfile,
} from './desktopProfile';

export interface ProfilePaneProps {
  apiBase: string;
  profile: ProfileSnapshot | null;
  avatarUrl: string | null;
  onBack: () => void;
  onSaved: (snapshot: ProfileSnapshot) => void;
  onLogout: () => void;
  loggingOut: boolean;
}

/**
 * 个人资料编辑页：显示名、头像、退出绑定。
 */
export default function ProfilePane({
  apiBase,
  profile,
  avatarUrl,
  onBack,
  onSaved,
  onLogout,
  loggingOut,
}: ProfilePaneProps) {
  const [displayName, setDisplayName] = useState(profile?.displayName ?? '');
  const [previewUrl, setPreviewUrl] = useState<string | null>(avatarUrl);
  const [pendingAvatarDataUrl, setPendingAvatarDataUrl] = useState<string | null>(null);
  const [clearAvatar, setClearAvatar] = useState(false);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const fileRef = useRef<HTMLInputElement>(null);
  const localPreviewRef = useRef<string | null>(null);

  useEffect(() => {
    setDisplayName(profile?.displayName ?? '');
  }, [profile?.displayName]);

  useEffect(() => {
    if (!pendingAvatarDataUrl && !clearAvatar) {
      setPreviewUrl(avatarUrl);
    }
  }, [avatarUrl, pendingAvatarDataUrl, clearAvatar]);

  useEffect(() => {
    return () => {
      if (localPreviewRef.current) {
        URL.revokeObjectURL(localPreviewRef.current);
      }
    };
  }, []);

  async function onPickFile(file: File | undefined) {
    if (!file) return;
    if (!file.type.startsWith('image/')) {
      setError('请选择图片文件');
      return;
    }
    setError(null);
    try {
      const dataUrl = await compressImageToJpegDataUrl(file, 256);
      setPendingAvatarDataUrl(dataUrl);
      setClearAvatar(false);
      setPreviewUrl(dataUrl);
    } catch (e) {
      setError(e instanceof Error ? e.message : '图片处理失败');
    }
  }

  async function onSubmit(e: FormEvent) {
    e.preventDefault();
    if (saving) return;
    setSaving(true);
    setError(null);
    try {
      const trimmed = displayName.trim();
      const body: {
        displayName?: string;
        avatarBase64?: string;
        clearAvatar?: boolean;
      } = { displayName: trimmed };

      if (clearAvatar) {
        body.clearAvatar = true;
      } else if (pendingAvatarDataUrl) {
        body.avatarBase64 = pendingAvatarDataUrl;
      }

      const snapshot = await updateProfile(apiBase, body);
      setPendingAvatarDataUrl(null);
      setClearAvatar(false);
      // 刷新服务端头像 blob（若有）
      if (snapshot.hasAvatar) {
        const url = await fetchAvatarObjectUrl(apiBase, snapshot.avatarRevision);
        setPreviewUrl(url);
      } else {
        setPreviewUrl(null);
      }
      onSaved(snapshot);
      await fetchProfile(apiBase);
    } catch (err) {
      setError(err instanceof Error ? err.message : '保存失败');
    } finally {
      setSaving(false);
    }
  }

  const shown = previewUrl || avatarUser;

  return (
    <div className="profile-pane">
      <header className="profile-header">
        <button type="button" className="profile-back" onClick={onBack}>
          ← 返回
        </button>
        <h1>个人资料</h1>
      </header>

      <form className="profile-form" onSubmit={(e) => void onSubmit(e)}>
        <div className="profile-avatar-block">
          <button
            type="button"
            className="profile-avatar-btn"
            onClick={() => fileRef.current?.click()}
            title="更换头像"
          >
            <img src={shown} alt="" />
            <span className="profile-avatar-hint">更换</span>
          </button>
          <input
            ref={fileRef}
            type="file"
            accept="image/jpeg,image/png,image/webp,image/*"
            style={{ display: 'none' }}
            onChange={(e) => {
              void onPickFile(e.target.files?.[0]);
              e.target.value = '';
            }}
          />
          {(profile?.hasAvatar || pendingAvatarDataUrl) && !clearAvatar && (
            <button
              type="button"
              className="profile-clear-avatar"
              onClick={() => {
                setClearAvatar(true);
                setPendingAvatarDataUrl(null);
                setPreviewUrl(null);
              }}
            >
              恢复默认头像
            </button>
          )}
        </div>

        <label className="profile-field">
          <span>显示名</span>
          <input
            type="text"
            value={displayName}
            maxLength={32}
            onChange={(e) => setDisplayName(e.target.value)}
            placeholder="怎么称呼你"
            disabled={saving}
          />
        </label>

        {profile?.wechatUserIdMasked && (
          <p className="profile-meta">微信绑定：{profile.wechatUserIdMasked}</p>
        )}

        {error && (
          <p className="profile-error" role="alert">
            {error}
          </p>
        )}

        <button type="submit" className="profile-save" disabled={saving || !displayName.trim()}>
          {saving ? '保存中…' : '保存'}
        </button>
      </form>

      <div className="profile-footer">
        <button
          type="button"
          className="home-logout"
          onClick={onLogout}
          disabled={loggingOut}
        >
          {loggingOut ? '退出中…' : '退出绑定'}
        </button>
      </div>
    </div>
  );
}
