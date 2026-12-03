import { useCallback, useEffect, useState } from 'react';
import { api, type BatchSummary, type DocumentSummary } from '../api';
import { StatusBadge } from '../components/StatusBadge';

export function BatchesView({ onToast }: { onToast: (message: string, tone?: 'ok' | 'err') => void }) {
  const [docs, setDocs] = useState<DocumentSummary[]>([]);
  const [batches, setBatches] = useState<BatchSummary[]>([]);
  const [name, setName] = useState('');
  const [selected, setSelected] = useState<Set<string>>(new Set());
  const [busy, setBusy] = useState(false);

  const load = useCallback(async () => {
    try {
      const [docPage, batchList] = await Promise.all([api.listDocuments(50), api.listBatches(50)]);
      setDocs(docPage.items);
      setBatches(batchList);
    } catch {
      /* transient */
    }
  }, []);

  useEffect(() => {
    load();
    const timer = window.setInterval(load, 3000);
    return () => window.clearInterval(timer);
  }, [load]);

  function toggle(documentId: string) {
    setSelected((prev) => {
      const next = new Set(prev);
      if (next.has(documentId)) next.delete(documentId); else next.add(documentId);
      return next;
    });
  }

  async function create() {
    if (selected.size === 0) {
      onToast('请先勾选文档', 'err');
      return;
    }
    setBusy(true);
    try {
      const batch = await api.createBatch(name || `批次-${Date.now()}`, Array.from(selected));
      onToast(`已创建批次 ${batch.batchId.slice(0, 8)}`, 'ok');
      setSelected(new Set());
      setName('');
      await load();
    } catch (error) {
      onToast(error instanceof Error ? error.message : '创建批次失败', 'err');
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="view">
      <div className="view-head">
        <h2>批次</h2>
      </div>

      <div className="panel batch-create">
        <div className="section-title">新建批次（勾选文档 → 批量处理 → 全部完成后自动汇总）</div>
        <div className="doc-picker">
          {docs.map((doc) => (
            <label key={doc.documentId} className={`pick ${selected.has(doc.documentId) ? 'on' : ''}`}>
              <input type="checkbox" checked={selected.has(doc.documentId)} onChange={() => toggle(doc.documentId)} />
              <span className="ellipsis">{doc.originalFilename}</span>
            </label>
          ))}
          {docs.length === 0 && <span className="dim">暂无文档，请先在「文档库」上传</span>}
        </div>
        <div className="row">
          <input className="search" placeholder="批次名称（可选）" value={name} onChange={(e) => setName(e.target.value)} />
          <button className="btn btn-primary" disabled={busy} onClick={create}>创建批次 ({selected.size})</button>
        </div>
      </div>

      <div className="panel">
        <table className="data-table">
          <thead>
            <tr>
              <th>批次</th>
              <th>状态</th>
              <th>进度</th>
              <th>概述</th>
              <th>创建</th>
            </tr>
          </thead>
          <tbody>
            {batches.map((batch) => {
              const summary = (batch.result as { summary?: string } | null)?.summary;
              return (
                <tr key={batch.batchId}>
                  <td className="mono">{batch.name || batch.batchId.slice(0, 8)}</td>
                  <td><StatusBadge status={batch.status} /></td>
                  <td className="mono">{batch.completed}/{batch.total}</td>
                  <td><span className="ellipsis dim" title={summary}>{summary || '—'}</span></td>
                  <td className="mono dim">{new Date(batch.createdAt).toLocaleTimeString('zh-CN', { hour12: false })}</td>
                </tr>
              );
            })}
          </tbody>
        </table>
        {batches.length === 0 && <div className="empty">暂无批次</div>}
      </div>
    </div>
  );
}