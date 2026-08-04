import { useEffect, useState } from 'react';
import {
  clearLocalAuth,
  fetchModelConfig,
  getDeviceId,
  updateModelConfig,
  type ModelConfig,
} from '../services/api';

interface Props {
  onUnbind: () => void;
}

export default function SettingsView({ onUnbind }: Props) {
  const [confirming, setConfirming] = useState(false);
  const [config, setConfig] = useState<ModelConfig | null>(null);
  const [configError, setConfigError] = useState('');
  const [editing, setEditing] = useState(false);

  // 编辑表单
  const [textModel, setTextModel] = useState('');
  const [textApiKey, setTextApiKey] = useState('');
  const [visionModel, setVisionModel] = useState('');
  const [visionApiKey, setVisionApiKey] = useState('');
  const [saving, setSaving] = useState(false);
  const [saveMsg, setSaveMsg] = useState('');

  const load = async () => {
    try {
      const c = await fetchModelConfig();
      setConfig(c);
      setTextModel(c.text.model === '未配置' ? '' : c.text.model);
      setVisionModel(c.vision.model === '未配置' ? '' : c.vision.model);
    } catch (e) {
      setConfigError(e instanceof Error ? e.message : String(e));
    }
  };

  useEffect(() => { void load(); }, []);

  const handleUnbind = () => {
    if (!confirming) { setConfirming(true); return; }
    clearLocalAuth();
    onUnbind();
  };

  const handleSave = async () => {
    setSaving(true);
    setSaveMsg('');
    try {
      await updateModelConfig({
        text: {
          model: textModel || undefined,
          apiKey: textApiKey || undefined,
        },
        vision: {
          model: visionModel || undefined,
          apiKey: visionApiKey || undefined,
        },
      });
      setSaveMsg('保存成功');
      setEditing(false);
      void load();
    } catch (e) {
      setSaveMsg(e instanceof Error ? e.message : '保存失败');
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="view settings-view">
      <div className="view-header">
        <h2>设置</h2>
      </div>

      {/* 模型配置 */}
      <section className="settings-section">
        <h3>模型</h3>
        {configError && <p className="view-error">{configError}</p>}
        {!config && !configError && <p className="view-loading">加载中…</p>}

        {config && !editing && (
          <>
            <ConfigRow label="文本模型" value={config.text.model} />
            <ConfigRow label="文本 API" value={maskUrl(config.text.apiUrl)} />
            <ConfigRow label="视觉模型" value={config.vision.model} />
            <ConfigRow label="视觉 API" value={maskUrl(config.vision.apiUrl)} />
            <button type="button" className="btn-sm" style={{ marginTop: 10 }}
              onClick={() => setEditing(true)}>
              ✏️ 修改
            </button>
          </>
        )}

        {config && editing && (
          <div className="edit-form">
            <div className="edit-group">
              <h4>文本模型</h4>
              <label className="edit-label">
                模型名
                <input value={textModel} onChange={(e) => setTextModel(e.target.value)}
                  placeholder={config.text.model === '未配置' ? '' : config.text.model} />
              </label>
              <label className="edit-label">
                API Key {config.text.hasApiKey && <span className="edit-exist">(已设置)</span>}
                <input type="password" value={textApiKey} onChange={(e) => setTextApiKey(e.target.value)}
                  placeholder="留空不修改" />
              </label>
            </div>
            <div className="edit-group">
              <h4>视觉模型</h4>
              <label className="edit-label">
                模型名
                <input value={visionModel} onChange={(e) => setVisionModel(e.target.value)}
                  placeholder={config.vision.model === '未配置' ? '' : config.vision.model} />
              </label>
              <label className="edit-label">
                API Key {config.vision.hasApiKey && <span className="edit-exist">(已设置)</span>}
                <input type="password" value={visionApiKey} onChange={(e) => setVisionApiKey(e.target.value)}
                  placeholder="留空不修改" />
              </label>
            </div>
            <div className="edit-actions">
              <button type="button" className="btn-sm" onClick={handleSave} disabled={saving}>
                {saving ? '保存中…' : '💾 保存'}
              </button>
              <button type="button" className="btn-sm" onClick={() => setEditing(false)}>
                取消
              </button>
              {saveMsg && <span className={saveMsg.includes('成功') ? 'edit-ok' : 'view-error'}>{saveMsg}</span>}
            </div>
          </div>
        )}
      </section>

      {/* 设备信息 */}
      <section className="settings-section">
        <h3>设备</h3>
        <div className="settings-row">
          <span className="settings-label">设备 ID</span>
          <code className="settings-value">{getDeviceId()}</code>
        </div>
      </section>

      {/* 账号解绑 */}
      <section className="settings-section">
        <h3>账号</h3>
        <p className="settings-hint">解绑后需重新扫码绑定。对话记录仍保留在本机。</p>
        {!confirming ? (
          <button type="button" className="btn-danger" onClick={handleUnbind}>解绑设备</button>
        ) : (
          <div className="settings-confirm">
            <p>确定解绑？此操作不可撤销。</p>
            <button type="button" className="btn-danger" onClick={handleUnbind}>确认解绑</button>
            <button type="button" className="btn-sm" onClick={() => setConfirming(false)}>取消</button>
          </div>
        )}
      </section>
    </div>
  );
}

function ConfigRow({ label, value }: { label: string; value: string }) {
  return (
    <div className="config-row">
      <span className="config-label">{label}</span>
      <span className="config-value">{value}</span>
    </div>
  );
}

function maskUrl(url: string): string {
  if (!url || url === '未配置') return url;
  try { return new URL(url).hostname; } catch { return url; }
}
