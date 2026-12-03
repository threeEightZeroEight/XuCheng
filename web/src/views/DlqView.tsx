import { useCallback, useEffect, useState } from 'react';
import { api, type TaskSummary } from '../api';
import { shortId } from '../utils';

export function DlqView({ onToast }: { onToast: (message: string, tone?: 'ok' | 'err') => void }) {
  const [items, setItems] = useState<TaskSummary[]>([]);
  const [selected, setSelected] = useState<Set<string>>(new Set());
  const [busy, setBusy] = useState(false);

  const load = useCallback(async () => {
    try {
      const page = await api.listDlq(50);
      setItems(page.items);
    } catch {
      /* transient */
    }
  }, []);

  useEffect(() => {
    load();
    const timer = window.setInterval(load, 3000);
    return () => window.clearInterval(timer);
  }, [load]);

  function toggle(taskId: string) {
    setSelected((prev) => {
      const next = new Set(prev);
      if (next.has(taskId)) next.delete(taskId); else next.add(taskId);
      return next;
    });
  }

  async function retry() {
    if (selected.size === 0) {
      onToast('请先勾选任务', 'err');
      return;
    }
    setBusy(true);
    try {
      const result = await api.retryDlq(Array.from(selected));
      onToast(`重试 ${result.retried} 个，跳过 ${result.skipped} 个`, result.retried > 0 ? 'ok' : 'err');
      setSelected(new Set());
      await load();
    } catch (error) {
      onToast(error instanceof Error ? error.message : '批量重试失败', 'err');
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="view">
      <div className="view-head">
        <h2>死信队列（FAILED）</h2>
        <button className="btn btn-primary" disabled={busy || selected.size === 0} onClick={retry}>
          批量重试 ({selected.size})
        </button>
      </div>
      <div className="panel">
        <table className="data-table">
          <thead>
            <tr>
              <th></th>
              <th>任务</th>
              <th>类型</th>
              <th>尝试</th>
              <th>创建</th>
            </tr>
          </thead>
          <tbody>
            {items.map((task) => (
              <tr key={task.taskId}>
                <td>
                  <input type="checkbox" checked={selected.has(task.taskId)} onChange={() => toggle(task.taskId)} />
                </td>
                <td className="mono">{shortId(task.taskId)}</td>
                <td className="dim">{task.taskType}</td>
                <td className="mono">{task.attemptCount}/{task.maxAttempts}</td>
                <td className="mono dim">{new Date(task.createdAt).toLocaleTimeString('zh-CN', { hour12: false })}</td>
              </tr>
            ))}
          </tbody>
        </table>
        {items.length === 0 && <div className="empty">死信为空，漂亮。</div>}
      </div>
    </div>
  );
}