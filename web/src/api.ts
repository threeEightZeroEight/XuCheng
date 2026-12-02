export type TaskStatus =
  | 'QUEUED'
  | 'RUNNING'
  | 'RETRY_WAIT'
  | 'SUCCEEDED'
  | 'FAILED'
  | 'CANCEL_REQUESTED'
  | 'CANCELLED';

export interface Progress {
  phase?: string;
  currentStep?: string | null;
  completedSteps?: number;
  totalSteps?: number;
}

export interface TaskSummary {
  taskId: string;
  taskType: string;
  status: TaskStatus;
  progress: Progress | null;
  attemptCount: number;
  maxAttempts: number;
  createdAt: string;
  completedAt: string | null;
  statusUrl: string;
}

export interface TaskDetail extends TaskSummary {
  result: unknown;
  errorCode: string | null;
  errorMessage: string | null;
  startedAt: string | null;
}

export interface StepRecord {
  id: string;
  taskId: string;
  stepKey: string;
  stepOrder: number;
  status: string;
  attemptCount: number;
  startedAt: string | null;
  completedAt: string | null;
  errorCode: string | null;
  errorMessage: string | null;
}

export interface TaskEvent {
  id: number;
  type: string;
  fromStatus: string | null;
  toStatus: string | null;
  detail: unknown;
  occurredAt: string;
}

export interface TaskListResponse {
  items: TaskSummary[];
  nextCursor: string | null;
}

export interface EventListResponse {
  items: TaskEvent[];
  nextCursor: string | null;
}

export interface CreateTaskResponse {
  taskId: string;
  status: TaskStatus;
  createdAt: string;
  statusUrl: string;
}

export class ApiRequestError extends Error {
  code: string;

  constructor(code: string, message: string) {
    super(message);
    this.code = code;
  }
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const response = await fetch(path, {
    ...init,
    headers: {
      'Content-Type': 'application/json',
      ...(init?.headers ?? {}),
    },
  });
  const text = await response.text();
  const data = text ? JSON.parse(text) : null;
  if (!response.ok) {
    const error = data && data.error ? data.error : { code: `HTTP_${response.status}`, message: response.statusText };
    throw new ApiRequestError(error.code ?? `HTTP_${response.status}`, error.message ?? 'Request failed');
  }
  return data as T;
}

function query(params: Record<string, string | number | undefined | null>): string {
  const search = new URLSearchParams();
  Object.entries(params).forEach(([key, value]) => {
    if (value !== undefined && value !== null && value !== '') {
      search.set(key, String(value));
    }
  });
  const qs = search.toString();
  return qs ? `?${qs}` : '';
}

export const api = {
  health(): Promise<{ status: string }> {
    return request('/actuator/health');
  },

  metricValue(name: string): Promise<number> {
    return request<{ measurements: { statistic: string; value: number }[] }>(`/actuator/metrics/${name}`)
      .then((body) => body.measurements?.[0]?.value ?? 0)
      .catch(() => 0);
  },

  listTasks(status?: string, cursor?: string | null, limit = 20): Promise<TaskListResponse> {
    return request(`/api/v1/tasks${query({ status, cursor, limit })}`);
  },

  getTask(taskId: string): Promise<TaskDetail> {
    return request(`/api/v1/tasks/${taskId}`);
  },

  getSteps(taskId: string): Promise<StepRecord[]> {
    return request(`/api/v1/tasks/${taskId}/steps`);
  },

  getEvents(taskId: string, limit = 50): Promise<EventListResponse> {
    return request(`/api/v1/tasks/${taskId}/events${query({ limit })}`);
  },

  createTask(body: unknown, idempotencyKey: string): Promise<CreateTaskResponse> {
    return request('/api/v1/tasks', {
      method: 'POST',
      headers: { 'Idempotency-Key': idempotencyKey },
      body: JSON.stringify(body),
    });
  },

  cancelTask(taskId: string): Promise<TaskDetail> {
    return request(`/api/v1/tasks/${taskId}/cancel`, { method: 'POST' });
  },

  retryTask(taskId: string): Promise<TaskDetail> {
    return request(`/api/v1/tasks/${taskId}/retry`, { method: 'POST' });
  },

  expireLease(taskId: string): Promise<unknown> {
    return request(`/api/v1/demo/tasks/${taskId}/expire-lease`, { method: 'POST' });
  },
};