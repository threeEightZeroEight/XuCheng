import { FormEvent, useState } from 'react';
import { api } from '../api';
import { SCENARIOS, newIdempotencyKey } from '../utils';

interface Props {
  onCreated: (taskId: string) => void;
  onToast: (message: string, tone?: 'ok' | 'err') => void;
}

export function SubmitPanel({ onCreated, onToast }: Props) {
  const [topic, setTopic] = useState('Java 后端任务恢复机制');
  const [sections, setSections] = useState('现状, 方案, 风险');
  const [scenario, setScenario] = useState('normal');
  const [maxAttempts, setMaxAttempts] = useState(3);
  const [priority, setPriority] = useState(5);
  const [busy, setBusy] = useState(false);

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (busy) return;
    setBusy(true);
    try {
      const sectionList = sections.split(',').map((s) => s.trim()).filter(Boolean);
      const demo = SCENARIOS.find((s) => s.key === scenario)?.demo;
      const body: Record<string, unknown> = {
        taskType: 'research_report',
        payload: { topic, sections: sectionList },
        options: { maxAttempts, priority },
      };
      if (demo) {
        (body.options as Record<string, unknown>).demo = demo;
      }
      const created = await api.createTask(body, newIdempotencyKey());
      onToast(`已提交 ${created.taskId.slice(0, 8)} · ${created.status}`, 'ok');
      onCreated(created.taskId);
    } catch (error) {
      onToast(error instanceof Error ? error.message : '提交失败', 'err');
    } finally {
      setBusy(false);
    }
  }

  return (
    <form className="panel submit-panel" onSubmit={submit}>
      <div className="panel-head">
        <span className="panel-title">// 提交任务</span>
        <span className="panel-hint">research_report</span>
      </div>

      <label className="field">
        <span>主题 topic</span>
        <input value={topic} onChange={(e) => setTopic(e.target.value)} placeholder="输入调研主题" />
      </label>

      <label className="field">
        <span>章节 sections（逗号分隔）</span>
        <input value={sections} onChange={(e) => setSections(e.target.value)} placeholder="现状, 方案, 风险" />
      </label>

      <label className="field">
        <span>演示场景</span>
        <select value={scenario} onChange={(e) => setScenario(e.target.value)}>
          {SCENARIOS.map((s) => (
            <option key={s.key} value={s.key}>
              {s.label}
            </option>
          ))}
        </select>
      </label>

      <div className="field-row">
        <label className="field">
          <span>最大尝试</span>
          <input
            type="number"
            min={1}
            max={20}
            value={maxAttempts}
            onChange={(e) => setMaxAttempts(Number(e.target.value))}
          />
        </label>
        <label className="field">
          <span>优先级（小=高）</span>
          <input
            type="number"
            min={1}
            max={99}
            value={priority}
            onChange={(e) => setPriority(Number(e.target.value))}
          />
        </label>
      </div>

      <button className="btn btn-primary" type="submit" disabled={busy}>
        {busy ? '提交中…' : '▶ 提交任务'}
      </button>
    </form>
  );
}