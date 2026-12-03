import { useState } from 'react';
import { api, type IssuedTenant } from '../api';

export function SettingsView({ onToast }: { onToast: (message: string, tone?: 'ok' | 'err') => void }) {
  const [tenant, setTenant] = useState(localStorage.getItem('xc_tenant') ?? '');
  const [apiKey, setApiKey] = useState(localStorage.getItem('xc_api_key') ?? '');
  const [name, setName] = useState('');
  const [issued, setIssued] = useState<IssuedTenant | null>(null);
  const [busy, setBusy] = useState(false);

  function save() {
    if (tenant) localStorage.setItem('xc_tenant', tenant); else localStorage.removeItem('xc_tenant');
    if (apiKey) localStorage.setItem('xc_api_key', apiKey); else localStorage.removeItem('xc_api_key');
    onToast('已保存；切换视图后生效', 'ok');
  }

  async function createTenant() {
    setBusy(true);
    try {
      const result = await api.createTenant(name || `tenant-${Date.now()}`);
      setIssued(result);
      onToast('已创建租户并签发 Key', 'ok');
    } catch (error) {
      onToast(error instanceof Error ? error.message : '创建租户失败', 'err');
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="view">
      <div className="view-head">
        <h2>设置</h2>
      </div>

      <div className="settings-grid">
        <div className="panel">
          <div className="section-title">当前身份</div>
          <label className="field">
            <span>租户 X-Tenant</span>
            <input value={tenant} onChange={(e) => setTenant(e.target.value)} placeholder="default" />
          </label>
          <label className="field">
            <span>API Key X-API-Key（开启鉴权时必填）</span>
            <input value={apiKey} onChange={(e) => setApiKey(e.target.value)} placeholder="xk_..." />
          </label>
          <button className="btn btn-primary" onClick={save}>保存身份</button>
        </div>

        <div className="panel">
          <div className="section-title">创建租户 / 发放 API Key</div>
          <label className="field">
            <span>租户名称</span>
            <input value={name} onChange={(e) => setName(e.target.value)} placeholder="acme" />
          </label>
          <button className="btn btn-primary" disabled={busy} onClick={createTenant}>创建并签发 Key</button>
          {issued && (
            <div className="issued">
              <div className="mono dim">tenantId: {issued.tenantId}</div>
              <div className="mono key">{issued.apiKey}</div>
              <div className="dim">API Key 仅此一次显示，请妥善保存。</div>
            </div>
          )}
        </div>
      </div>
    </div>
  );
}