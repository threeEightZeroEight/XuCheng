import { useCallback, useEffect, useRef, useState, type ChangeEvent } from 'react';
import { api, type DocumentSummary } from '../api';
import { StatusBadge } from '../components/StatusBadge';

function fmtSize(n: number): string {
  if (n < 1024) return `${n} B`;
  if (n < 1048576) return `${(n / 1024).toFixed(1)} KB`;
  return `${(n / 1048576).toFixed(1)} MB`;
}

export function DocumentsView({ onToast }: { onToast: (message: string, tone?: 'ok' | 'err') => void }) {
  const [docs, setDocs] = useState<DocumentSummary[]>([]);
  const [busy, setBusy] = useState(false);
  const fileRef = useRef<HTMLInputElement>(null);

  const load = useCallback(async () => {
    try {
      const page = await api.listDocuments(50);
      setDocs(page.items);
    } catch {
      /* transient */
    }
  }, []);

  useEffect(() => {
    load();
    const timer = window.setInterval(load, 3000);
    return () => window.clearInterval(timer);
  }, [load]);

  async function onFile(event: ChangeEvent<HTMLInputElement>) {
    const file = event.target.files?.[0];
    if (!file) return;
    setBusy(true);
    try {
      await api.uploadDocument(file);
      onToast(`已上传 ${file.name}`, 'ok');
      await load();
    } catch (error) {
      onToast(error instanceof Error ? error.message : '上传失败', 'err');
    } finally {
      setBusy(false);
      if (fileRef.current) fileRef.current.value = '';
    }
  }

  async function process(documentId: string) {
    try {
      await api.processDocument(documentId);
      onToast('已提交处理', 'ok');
      await load();
    } catch (error) {
      onToast(error instanceof Error ? error.message : '处理失败', 'err');
    }
  }

  return (
    <div className="view">
      <div className="view-head">
        <h2>文档库</h2>
        <label className="upload-btn">
          <input ref={fileRef} type="file" onChange={onFile} disabled={busy} hidden />
          <span className="btn btn-primary">{busy ? '上传中…' : '＋ 上传文档'}</span>
        </label>
      </div>
      <div className="panel">
        <table className="data-table">
          <thead>
            <tr>
              <th>文件</th>
              <th>状态</th>
              <th>大小</th>
              <th>分块</th>
              <th>创建</th>
              <th></th>
            </tr>
          </thead>
          <tbody>
            {docs.map((doc) => {
              const chunks = (doc.result as { chunkCount?: number } | null)?.chunkCount;
              return (
                <tr key={doc.documentId}>
                  <td>
                    <span className="ellipsis" title={doc.originalFilename}>{doc.originalFilename}</span>
                  </td>
                  <td><StatusBadge status={doc.status} /></td>
                  <td className="mono dim">{fmtSize(doc.sizeBytes)}</td>
                  <td className="mono">{chunks ?? '—'}</td>
                  <td className="mono dim">{new Date(doc.createdAt).toLocaleTimeString('zh-CN', { hour12: false })}</td>
                  <td className="row-actions">
                    <button
                      className="btn btn-ghost"
                      disabled={busy || doc.status === 'PROCESSING'}
                      onClick={() => process(doc.documentId)}
                    >
                      处理
                    </button>
                    <a className="btn btn-ghost" href={doc.downloadUrl}>下载</a>
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
        {docs.length === 0 && <div className="empty">暂无文档，点击右上角上传</div>}
      </div>
    </div>
  );
}