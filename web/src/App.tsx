import { useCallback, useEffect, useRef, useState } from 'react';
import { api, type TaskSummary } from './api';
import { DetailDrawer } from './components/DetailDrawer';
import { MetricsBar } from './components/MetricsBar';
import { SubmitPanel } from './components/SubmitPanel';
import { TaskList } from './components/TaskList';

interface Toast {
  id: number;
  message: string;
  tone: 'ok' | 'err';
}

export default function App() {
  const [items, setItems] = useState<TaskSummary[]>([]);
  const [nextCursor, setNextCursor] = useState<string | null>(null);
  const [filter, setFilter] = useState('');
  const [search, setSearch] = useState('');
  const [loading, setLoading] = useState(false);
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [toasts, setToasts] = useState<Toast[]>([]);
  const [health, setHealth] = useState<'up' | 'down' | 'unknown'>('unknown');
  const [now, setNow] = useState(() => new Date());

  const filterRef = useRef(filter);
  filterRef.current = filter;

  const pushToast = useCallback((message: string, tone: 'ok' | 'err' = 'ok') => {
    const id = Date.now() + Math.random();
    setToasts((prev) => [...prev, { id, message, tone }]);
    window.setTimeout(() => setToasts((prev) => prev.filter((t) => t.id !== id)), 3600);
  }, []);

  const loadFirst = useCallback(async () => {
    try {
      const page = await api.listTasks(filterRef.current || undefined, null, 20);
      setItems(page.items);
      setNextCursor(page.nextCursor);
    } catch {
      /* transient network error */
    }
  }, []);

  useEffect(() => {
    setLoading(true);
    loadFirst().finally(() => setLoading(false));
    const timer = window.setInterval(loadFirst, 2000);
    return () => window.clearInterval(timer);
  }, [loadFirst, filter]);

  useEffect(() => {
    loadFirst();
  }, [filter, loadFirst]);

  useEffect(() => {
    const check = async () => {
      try {
        const result = await api.health();
        setHealth(result.status === 'UP' ? 'up' : 'down');
      } catch {
        setHealth('down');
      }
    };
    check();
    const timer = window.setInterval(check, 5000);
    return () => window.clearInterval(timer);
  }, []);

  useEffect(() => {
    const timer = window.setInterval(() => setNow(new Date()), 1000);
    return () => window.clearInterval(timer);
  }, []);

  async function loadMore() {
    if (!nextCursor) return;
    try {
      const page = await api.listTasks(filter || undefined, nextCursor, 20);
      setItems((prev) => [...prev, ...page.items]);
      setNextCursor(page.nextCursor);
    } catch {
      /* ignore */
    }
  }

  return (
    <div className="app">
      <header className="topbar">
        <div className="brand">
          <span className="brand-mark" data-text="XC">XC</span>
          <span className="brand-name">// 续程 · TASK CONSOLE</span>
        </div>
        <div className="topbar-right">
          <span className={`health health-${health}`}>
            <i className="dot" />
            {health === 'up' ? 'ONLINE' : health === 'down' ? 'OFFLINE' : 'LINK…'}
          </span>
          <span className="mono dim">{now.toLocaleTimeString('zh-CN', { hour12: false })}</span>
        </div>
      </header>

      <MetricsBar />

      <main className="layout">
        <div className="col-left">
          <SubmitPanel
            onCreated={(id) => {
              setSelectedId(id);
              loadFirst();
            }}
            onToast={pushToast}
          />
        </div>
        <div className="col-right">
          <TaskList
            items={items}
            selectedId={selectedId}
            filter={filter}
            search={search}
            loading={loading}
            hasMore={!!nextCursor}
            onFilterChange={setFilter}
            onSearchChange={setSearch}
            onSelect={setSelectedId}
            onLoadMore={loadMore}
          />
        </div>
      </main>

      {selectedId && <div className="drawer-backdrop" onClick={() => setSelectedId(null)} />}
      {selectedId && (
        <DetailDrawer
          taskId={selectedId}
          onClose={() => setSelectedId(null)}
          onToast={pushToast}
        />
      )}

      <div className="toasts">
        {toasts.map((toast) => (
          <div key={toast.id} className={`toast toast-${toast.tone}`}>
            {toast.message}
          </div>
        ))}
      </div>
    </div>
  );
}