import type { TaskStatus } from './api';

export const STATUS_LABELS: Record<string, string> = {
  QUEUED: '排队',
  RUNNING: '运行',
  RETRY_WAIT: '重试等待',
  SUCCEEDED: '成功',
  FAILED: '失败',
  CANCEL_REQUESTED: '取消中',
  CANCELLED: '已取消',
  UPLOADED: '已上传',
  PROCESSING: '处理中',
  READY: '就绪',
  COMPLETED: '已完成',
  PARTIALLY_FAILED: '部分失败',
};

export const TERMINAL: TaskStatus[] = ['SUCCEEDED', 'FAILED', 'CANCELLED'];

export const FILTERS: { key: string; label: string }[] = [
  { key: '', label: '全部' },
  { key: 'RUNNING', label: '运行' },
  { key: 'QUEUED', label: '排队' },
  { key: 'RETRY_WAIT', label: '重试等待' },
  { key: 'SUCCEEDED', label: '成功' },
  { key: 'FAILED', label: '失败' },
  { key: 'CANCELLED', label: '已取消' },
];

export interface Scenario {
  key: string;
  label: string;
  demo?: Record<string, unknown>;
}

export const SCENARIOS: Scenario[] = [
  { key: 'normal', label: '正常执行' },
  { key: 'slow', label: '慢任务（延迟 3s）', demo: { step: 'save_report', delayMs: 3000 } },
  { key: 'commitThenTimeout', label: '副作用已提交但超时', demo: { step: 'save_report', commitThenTimeout: true } },
  { key: 'failBeforeEffect', label: '副作用前可重试失败', demo: { step: 'save_report', failBeforeEffect: true } },
  { key: 'failPermanent', label: '不可重试业务错误', demo: { step: 'save_report', failPermanent: true } },
  { key: 'crashAfterStep', label: '检查点后模拟崩溃', demo: { step: 'collect_sources', crashAfterStep: true } },
];

export function statusLabel(status: string): string {
  return STATUS_LABELS[status] ?? status;
}

export function shortId(id: string): string {
  return id.slice(0, 8);
}

export function timeAgo(iso: string | null): string {
  if (!iso) return '—';
  const diff = Date.now() - new Date(iso).getTime();
  if (diff < 1000) return '刚刚';
  const seconds = Math.floor(diff / 1000);
  if (seconds < 60) return `${seconds} 秒前`;
  const minutes = Math.floor(seconds / 60);
  if (minutes < 60) return `${minutes} 分钟前`;
  const hours = Math.floor(minutes / 60);
  if (hours < 24) return `${hours} 小时前`;
  return new Date(iso).toLocaleDateString('zh-CN');
}

export function clock(iso: string | null): string {
  if (!iso) return '—';
  return new Date(iso).toLocaleTimeString('zh-CN', { hour12: false });
}

export function newIdempotencyKey(): string {
  if (typeof crypto !== 'undefined' && 'randomUUID' in crypto) {
    return crypto.randomUUID();
  }
  return `idem-${Date.now()}-${Math.random().toString(16).slice(2)}`;
}