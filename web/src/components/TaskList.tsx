import type { TaskSummary } from '../api';
import { FILTERS, clock, shortId, timeAgo } from '../utils';
import { StatusBadge } from './StatusBadge';

interface Props {
  items: TaskSummary[];
  selectedId: string | null;
  filter: string;
  search: string;
  loading: boolean;
  hasMore: boolean;
  onFilterChange: (value: string) => void;
  onSearchChange: (value: string) => void;
  onSelect: (taskId: string) => void;
  onLoadMore: () => void;
}

function progressText(task: TaskSummary): { done: number; total: number } {
  const done = task.progress?.completedSteps ?? 0;
  const total = task.progress?.totalSteps ?? 0;
  return { done, total };
}

export function TaskList({
  items,
  selectedId,
  filter,
  search,
  loading,
  hasMore,
  onFilterChange,
  onSearchChange,
  onSelect,
  onLoadMore,
}: Props) {
  const visible = items.filter((task) => {
    if (!search.trim()) return true;
    const needle = search.trim().toLowerCase();
    return task.taskId.toLowerCase().includes(needle) || task.taskType.toLowerCase().includes(needle);
  });

  return (
    <section className="panel list-panel">
      <div className="panel-head">
        <span className="panel-title">// 任务队列</span>
        <input
          className="search"
          placeholder="搜索 taskId / 类型"
          value={search}
          onChange={(e) => onSearchChange(e.target.value)}
        />
      </div>

      <div className="filters">
        {FILTERS.map((f) => (
          <button
            key={f.key || 'all'}
            className={`chip ${filter === f.key ? 'active' : ''}`}
            onClick={() => onFilterChange(f.key)}
            type="button"
          >
            {f.label}
          </button>
        ))}
      </div>

      <div className="table-wrap">
        <table className="task-table">
          <thead>
            <tr>
              <th>任务</th>
              <th>状态</th>
              <th>进度</th>
              <th>尝试</th>
              <th>创建</th>
            </tr>
          </thead>
          <tbody>
            {visible.length === 0 && (
              <tr>
                <td colSpan={5} className="empty-row">
                  {loading ? '加载中…' : '暂无任务，提交一个试试 →'}
                </td>
              </tr>
            )}
            {visible.map((task) => {
              const { done, total } = progressText(task);
              const pct = total > 0 ? Math.round((done / total) * 100) : task.status === 'SUCCEEDED' ? 100 : 0;
              return (
                <tr
                  key={task.taskId}
                  className={`task-row ${selectedId === task.taskId ? 'selected' : ''}`}
                  onClick={() => onSelect(task.taskId)}
                >
                  <td>
                    <span className="task-id">{shortId(task.taskId)}</span>
                    <span className="task-type">{task.taskType}</span>
                  </td>
                  <td>
                    <StatusBadge status={task.status} />
                  </td>
                  <td>
                    <div className="progress-cell">
                      <div className="bar">
                        <div className="bar-fill" style={{ width: `${pct}%` }} />
                      </div>
                      <span className="progress-num">
                        {total > 0 ? `${done}/${total}` : '—'}
                      </span>
                    </div>
                  </td>
                  <td className="mono">
                    {task.attemptCount}/{task.maxAttempts}
                  </td>
                  <td className="mono dim" title={clock(task.createdAt)}>
                    {timeAgo(task.createdAt)}
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>

      {hasMore && (
        <button className="btn btn-ghost load-more" onClick={onLoadMore} type="button">
          加载更多
        </button>
      )}
    </section>
  );
}