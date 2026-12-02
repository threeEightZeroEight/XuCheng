import { useEffect, useState } from 'react';
import { api, ApiRequestError, type StepRecord, type TaskDetail, type TaskEvent } from '../api';
import { TERMINAL } from '../utils';
import { StatusBadge } from './StatusBadge';

interface Props {
  taskId: string;
  onClose: () => void;
  onToast: (message: string, tone?: 'ok' | 'err') => void;
}

export function DetailDrawer({ taskId, onClose, onToast }: Props) {
  const [task, setTask] = useState<TaskDetail | null>(null);
  const [steps, setSteps] = useState<StepRecord[]>([]);
  const [events, setEvents] = useState<TaskEvent[]>([]);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    let active = true;
    const load = async () => {
      try {
        const [detail, stepList, eventList] = await Promise.all([
          api.getTask(taskId),
          api.getSteps(taskId),
          api.getEvents(taskId),
        ]);
        if (!active) return;
        setTask(detail);
        setSteps(stepList);
        setEvents(eventList.items);
      } catch {
        /* transient */
      }
    };
    load();
    const timer = window.setInterval(load, 1500);
    return () => {
      active = false;
      window.clearInterval(timer);
    };
  }, [taskId]);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose();
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [onClose]);

  async function act(action: 'cancel' | 'retry' | 'crash') {
    if (busy) return;
    setBusy(true);
    try {
      if (action === 'cancel') {
        await api.cancelTask(taskId);
        onToast('已发送取消请求', 'ok');
      } else if (action === 'retry') {
        const detail = await api.retryTask(taskId);
        onToast(`已创建重试任务 ${detail.taskId.slice(0, 8)}`, 'ok');
      } else {
        await api.expireLease(taskId);
        onToast('已模拟租约过期（触发恢复）', 'ok');
      }
      const detail = await api.getTask(taskId);
      setTask(detail);
    } catch (error) {
      const message = error instanceof ApiRequestError ? `${error.code}: ${error.message}` : '操作失败';
      onToast(message, 'err');
    } finally {
      setBusy(false);
    }
  }

  if (!task) {
    return (
      <aside className="drawer">
        <div className="drawer-loading">加载中…</div>
      </aside>
    );
  }

  const terminal = TERMINAL.includes(task.status);
  const canCancel = !terminal && task.status !== 'CANCEL_REQUESTED';
  const canRetry = task.status === 'FAILED' || task.status === 'CANCELLED';
  const canCrash = task.status === 'RUNNING';

  return (
    <aside className="drawer">
      <div className="drawer-head">
        <div>
          <div className="drawer-title">{task.taskType}</div>
          <div className="drawer-id mono">{task.taskId}</div>
        </div>
        <button className="icon-btn" onClick={onClose} title="关闭 (Esc)">
          ✕
        </button>
      </div>

      <div className="drawer-status">
        <StatusBadge status={task.status} />
        <span className="mono dim">
          尝试 {task.attemptCount}/{task.maxAttempts}
        </span>
        {task.errorCode && <span className="error-code mono">{task.errorCode}</span>}
      </div>

      <div className="drawer-actions">
        <button className="btn btn-danger" disabled={!canCancel || busy} onClick={() => act('cancel')}>
          取消
        </button>
        <button className="btn btn-primary" disabled={!canRetry || busy} onClick={() => act('retry')}>
          重试
        </button>
        <button className="btn btn-ghost" disabled={!canCrash || busy} onClick={() => act('crash')}>
          模拟崩溃
        </button>
      </div>

      <div className="drawer-section">
        <div className="section-title">步骤检查点</div>
        <div className="steps">
          {steps.length === 0 && <div className="dim">—</div>}
          {steps.map((step) => (
            <div className="step" key={step.id}>
              <span className={`step-dot step-${step.status}`} />
              <span className="step-key mono">{step.stepKey}</span>
              <span className={`step-status mono st-${step.status}`}>{step.status}</span>
              <span className="dim mono">×{step.attemptCount}</span>
            </div>
          ))}
        </div>
      </div>

      <div className="drawer-section">
        <div className="section-title">事件时间线</div>
        <ul className="timeline">
          {events.map((e) => (
            <li key={e.id}>
              <span className="tl-type">{e.type}</span>
              <span className="tl-time mono dim">
                {new Date(e.occurredAt).toLocaleTimeString('zh-CN', { hour12: false })}
              </span>
            </li>
          ))}
        </ul>
      </div>

      {task.result != null && (
        <div className="drawer-section">
          <div className="section-title">最终结果</div>
          <pre className="result-json">{JSON.stringify(task.result, null, 2)}</pre>
        </div>
      )}
    </aside>
  );
}