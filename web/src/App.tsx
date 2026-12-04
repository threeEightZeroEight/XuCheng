import { useCallback, useEffect, useState } from 'react';
import { api } from './api';
import { ErrorBoundary } from './components/ErrorBoundary';
import { BatchesView } from './views/BatchesView';
import { DlqView } from './views/DlqView';
import { DocumentsView } from './views/DocumentsView';
import { OverviewView } from './views/OverviewView';
import { SettingsView } from './views/SettingsView';

type ViewKey = 'overview' | 'documents' | 'batches' | 'dlq' | 'settings';

const VIEWS: ViewKey[] = ['overview', 'documents', 'batches', 'dlq', 'settings'];

const NAV: { key: ViewKey; label: string; icon: string }[] = [
  { key: 'overview', label: '概览', icon: '◈' },
  { key: 'documents', label: '文档库', icon: '▤' },
  { key: 'batches', label: '批次', icon: '⧉' },
  { key: 'dlq', label: '死信', icon: '☠' },
  { key: 'settings', label: '设置', icon: '⚙' },
];

function viewFromHash(): ViewKey {
  const raw = window.location.hash.replace(/^#\/?/, '');
  return (VIEWS as string[]).includes(raw) ? (raw as ViewKey) : 'overview';
}

interface Toast {
  id: number;
  message: string;
  tone: 'ok' | 'err';
}

export default function App() {
  const [view, setView] = useState<ViewKey>(() => viewFromHash());
  const [toasts, setToasts] = useState<Toast[]>([]);
  const [health, setHealth] = useState<'up' | 'down' | 'unknown'>('unknown');
  const [now, setNow] = useState(() => new Date());

  const pushToast = useCallback((message: string, tone: 'ok' | 'err' = 'ok') => {
    const id = Date.now() + Math.random();
    setToasts((prev) => [...prev, { id, message, tone }]);
    window.setTimeout(() => setToasts((prev) => prev.filter((t) => t.id !== id)), 3600);
  }, []);

  useEffect(() => {
    const onHash = () => setView(viewFromHash());
    window.addEventListener('hashchange', onHash);
    return () => window.removeEventListener('hashchange', onHash);
  }, []);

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

  function navigate(key: ViewKey) {
    setView(key);
    window.location.hash = `/${key}`;
  }

  return (
    <div className="app">
      <header className="topbar">
        <div className="brand">
          <span className="brand-mark">XC</span>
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

      <div className="shell">
        <nav className="sidebar">
          {NAV.map((item) => (
            <button
              key={item.key}
              className={`nav-item ${view === item.key ? 'active' : ''}`}
              onClick={() => navigate(item.key)}
            >
              <span className="nav-icon">{item.icon}</span>
              {item.label}
            </button>
          ))}
          <div className="sidebar-foot mono dim">v1.0 · M7</div>
        </nav>

        <main className="content">
          <ErrorBoundary key={view}>
            {view === 'overview' && <OverviewView onToast={pushToast} />}
            {view === 'documents' && <DocumentsView onToast={pushToast} />}
            {view === 'batches' && <BatchesView onToast={pushToast} />}
            {view === 'dlq' && <DlqView onToast={pushToast} />}
            {view === 'settings' && <SettingsView onToast={pushToast} />}
          </ErrorBoundary>
        </main>
      </div>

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