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

export interface DocumentSummary {
  documentId: string;
  originalFilename: string;
  contentType: string | null;
  sizeBytes: number;
  contentHash: string;
  status: string;
  taskId: string | null;
  result: Record<string, unknown> | null;
  createdAt: string;
  downloadUrl: string;
}

export interface DocumentListResponse {
  items: DocumentSummary[];
  nextCursor: string | null;
}

export interface BatchItem {
  documentId: string;
  taskId: string;
  taskStatus: string;
  documentStatus: string;
}

export interface BatchSummary {
  batchId: string;
  name: string | null;
  status: string;
  total: number;
  completed: number;
  failed: number;
  items: BatchItem[];
  result: Record<string, unknown> | null;
  createdAt: string;
}

export interface DlqRetryItem {
  taskId: string;
  status: string;
  newTaskId: string | null;
  reason: string | null;
}

export interface DlqRetryResponse {
  results: DlqRetryItem[];
  retried: number;
  skipped: number;
}

export interface IssuedTenant {
  tenantId: string;
  apiKey: string;
}

export class ApiRequestError extends Error {
  code: string;

  constructor(code: string, message: string) {
    super(message);
    this.code = code;
  }
}

function authHeaders(): Record<string, string> {
  const headers: Record<string, string> = {};
  const apiKey = localStorage.getItem('xc_api_key');
  const tenant = localStorage.getItem('xc_tenant');
  if (apiKey) headers['X-API-Key'] = apiKey;
  if (tenant) headers['X-Tenant'] = tenant;
  return headers;
}

async function parse<T>(response: Response): Promise<T> {
  const text = await response.text();
  const data = text ? JSON.parse(text) : null;
  if (!response.ok) {
    const error = data && data.error ? data.error : { code: `HTTP_${response.status}`, message: response.statusText };
    throw new ApiRequestError(error.code ?? `HTTP_${response.status}`, error.message ?? 'Request failed');
  }
  return data as T;
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const response = await fetch(path, {
    ...init,
    headers: {
      'Content-Type': 'application/json',
      ...authHeaders(),
      ...(init?.headers ?? {}),
    },
  });
  return parse<T>(response);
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
    return request<{ measurements: { value: number }[] }>(`/actuator/metrics/${name}`)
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

  listDocuments(limit = 50): Promise<DocumentListResponse> {
    return request(`/api/v1/documents${query({ limit })}`);
  },

  async uploadDocument(file: File): Promise<DocumentSummary> {
    const form = new FormData();
    form.append('file', file);
    const response = await fetch('/api/v1/documents', {
      method: 'POST',
      headers: authHeaders(),
      body: form,
    });
    return parse<DocumentSummary>(response);
  },

  processDocument(documentId: string): Promise<{ documentId: string; taskId: string; status: string }> {
    return request(`/api/v1/documents/${documentId}/process`, { method: 'POST' });
  },

  listBatches(limit = 50): Promise<BatchSummary[]> {
    return request(`/api/v1/batches${query({ limit })}`);
  },

  createBatch(name: string, documentIds: string[]): Promise<BatchSummary> {
    return request('/api/v1/batches', {
      method: 'POST',
      body: JSON.stringify({ name, documentIds }),
    });
  },

  getBatch(batchId: string): Promise<BatchSummary> {
    return request(`/api/v1/batches/${batchId}`);
  },

  listDlq(limit = 50): Promise<TaskListResponse> {
    return request(`/api/v1/dlq${query({ limit })}`);
  },

  retryDlq(taskIds: string[]): Promise<DlqRetryResponse> {
    return request('/api/v1/dlq/retry', {
      method: 'POST',
      body: JSON.stringify({ taskIds }),
    });
  },

  createTenant(name: string): Promise<IssuedTenant> {
    return request('/api/v1/admin/tenants', {
      method: 'POST',
      body: JSON.stringify({ name }),
    });
  },

  expireLease(taskId: string): Promise<unknown> {
    return request(`/api/v1/demo/tasks/${taskId}/expire-lease`, { method: 'POST' });
  },
};