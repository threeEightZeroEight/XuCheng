import { useEffect, useState } from 'react';
import { api } from '../api';

interface MetricDef {
  name: string;
  label: string;
  tone: string;
}

const METRICS: MetricDef[] = [
  { name: 'xucheng.tasks.queued', label: '排队', tone: 'amber' },
  { name: 'xucheng.tasks.running', label: '运行', tone: 'cyan' },
  { name: 'xucheng.tasks.retry_wait', label: '重试等待', tone: 'magenta' },
  { name: 'xucheng.tasks.succeeded', label: '成功', tone: 'green' },
  { name: 'xucheng.tasks.failed', label: '失败', tone: 'red' },
];

export function MetricsBar() {
  const [values, setValues] = useState<Record<string, number>>({});
  const [concurrency, setConcurrency] = useState<number>(0);

  useEffect(() => {
    let active = true;
    const load = async () => {
      const entries = await Promise.all(METRICS.map(async (m) => [m.name, await api.metricValue(m.name)] as const));
      const concurrencyValue = await api.metricValue('xucheng.worker.concurrency');
      if (!active) return;
      setValues(Object.fromEntries(entries));
      setConcurrency(concurrencyValue);
    };
    load();
    const timer = window.setInterval(load, 4000);
    return () => {
      active = false;
      window.clearInterval(timer);
    };
  }, []);

  return (
    <section className="metrics">
      {METRICS.map((m) => (
        <div className={`metric tone-${m.tone}`} key={m.name}>
          <span className="metric-value">{values[m.name] ?? 0}</span>
          <span className="metric-label">{m.label}</span>
        </div>
      ))}
      <div className="metric tone-violet">
        <span className="metric-value">{concurrency || 4}</span>
        <span className="metric-label">并发</span>
      </div>
    </section>
  );
}