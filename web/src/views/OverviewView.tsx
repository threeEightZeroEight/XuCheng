import { useCallback, useEffect, useRef, useState } from 'react';
import { api, type TaskSummary } from '../api';
import { DetailDrawer } from '../components/DetailDrawer';
import { MetricsBar } from '../components/MetricsBar';
import { SubmitPanel } from '../components/SubmitPanel';
import { TaskList } from '../components/TaskList';

export function OverviewView({ onToast }: { onToast: (message: string, tone?: 'ok' | 'err') => void }) {
  const [items, setItems] = useState<TaskSummary[]>([]);
  const [nextCursor, setNextCursor] = useState<string | null>(null);
  const [filter, setFilter] = useState('');
  const [search, setSearch] = useState('');
  const [loading, setLoading] = useState(false);
  const [selectedId, setSelectedId] = useState<string | null>(null);

  const filterRef = useRef(filter);
  filterRef.current = filter;

  const loadFirst = useCallback(async () => {
    try {
      const page = await api.listTasks(filterRef.current || undefined, null, 20);
      setItems(page.items);
      setNextCursor(page.nextCursor);
    } catch {
      /* transient */
    }
  }, []);

  useEffect(() => {
    setLoading(true);
    loadFirst().finally(() => setLoading(false));
    const timer = window.setInterval(loadFirst, 2000);
    return () => window.clearInterval(timer);
  }, [loadFirst, filter]);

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
    <div className="overview">
      <MetricsBar />
      <div className="layout">
        <div className="col-left">
          <SubmitPanel
            onCreated={(id) => {
              setSelectedId(id);
              loadFirst();
            }}
            onToast={onToast}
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
      </div>

      {selectedId && <div className="drawer-backdrop" onClick={() => setSelectedId(null)} />}
      {selectedId && (
        <DetailDrawer taskId={selectedId} onClose={() => setSelectedId(null)} onToast={onToast} />
      )}
    </div>
  );
}