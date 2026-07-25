import { API_BASE } from '../constants/app.constants';
import { AppException } from '../errors/AppException';
import { logger } from '../logger/logger';
import type {
  ApiError,
  BatchReorderConfirmResult,
  BatchReorderPayload,
  BatchReorderPreview,
  CancelPayload,
  CompletePayload,
  DispatchPayload,
  FarmOverview,
  FarmTask,
  ReassignPayload,
  RecommendResult,
  TaskCreatePayload,
  TaskDispatchHistory,
  TaskUpdatePayload,
} from '../types/domain';

async function parseError(response: Response, fallback: string): Promise<AppException> {
  let code = 'HTTP_' + response.status;
  let message = fallback;
  try {
    const body = (await response.json()) as ApiError;
    if (body?.code) code = body.code;
    if (body?.message) message = body.message;
  } catch {
    logger.warn('error response was not JSON');
  }
  return new AppException(code, message);
}

async function request<T>(url: string, init: RequestInit, fallback: string): Promise<T> {
  const response = await fetch(url, {
    headers: { 'Content-Type': 'application/json', ...(init.headers || {}) },
    ...init,
  });
  if (!response.ok) {
    throw await parseError(response, fallback);
  }
  if (response.status === 204) {
    return undefined as unknown as T;
  }
  return (await response.json()) as T;
}

export const fetchFarmOverview = async (): Promise<FarmOverview> => {
  try {
    return await request<FarmOverview>(`${API_BASE}/dashboard/overview`, { method: 'GET' }, '无法加载农机调度看板数据');
  } catch (err) {
    logger.error('overview request failed', err);
    if (err instanceof AppException) throw err;
    throw new AppException('OVERVIEW_FAILED', '无法加载农机调度看板数据');
  }
};

const idem = (): string => `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;

export const listTasks = (): Promise<FarmTask[]> =>
  request<FarmTask[]>(`${API_BASE}/tasks`, { method: 'GET' }, '加载任务失败');

export const getTask = (id: number): Promise<FarmTask> =>
  request<FarmTask>(`${API_BASE}/tasks/${id}`, { method: 'GET' }, '加载任务失败');

export const createTask = (payload: TaskCreatePayload): Promise<FarmTask> =>
  request<FarmTask>(`${API_BASE}/tasks`, {
    method: 'POST',
    body: JSON.stringify({ ...payload, idempotencyKey: payload.idempotencyKey || idem() }),
  }, '新建任务失败');

export const updateTask = (id: number, payload: TaskUpdatePayload): Promise<FarmTask> =>
  request<FarmTask>(`${API_BASE}/tasks/${id}`, {
    method: 'PUT',
    body: JSON.stringify({ ...payload, idempotencyKey: payload.idempotencyKey || idem() }),
  }, '编辑任务失败');

export const recommendForTask = (id: number): Promise<RecommendResult> =>
  request<RecommendResult>(`${API_BASE}/tasks/${id}/recommend`, { method: 'GET' }, '推荐资源失败');

export const recommendForWindow = (start: string, end: string, taskType?: string): Promise<RecommendResult> =>
  request<RecommendResult>(`${API_BASE}/tasks/recommend`, {
    method: 'POST',
    body: JSON.stringify({ start, end, taskType }),
  }, '推荐资源失败');

export const dispatchTask = (id: number, payload: DispatchPayload): Promise<FarmTask> =>
  request<FarmTask>(`${API_BASE}/tasks/${id}/dispatch`, {
    method: 'POST',
    body: JSON.stringify({ ...payload, idempotencyKey: payload.idempotencyKey || idem() }),
  }, '派单失败');

export const reassignTask = (id: number, payload: ReassignPayload): Promise<FarmTask> =>
  request<FarmTask>(`${API_BASE}/tasks/${id}/reassign`, {
    method: 'POST',
    body: JSON.stringify({ ...payload, idempotencyKey: payload.idempotencyKey || idem() }),
  }, '改派失败');

export const cancelTask = (id: number, payload: CancelPayload = {}): Promise<FarmTask> =>
  request<FarmTask>(`${API_BASE}/tasks/${id}/cancel`, {
    method: 'POST',
    body: JSON.stringify({ ...payload, idempotencyKey: payload.idempotencyKey || idem() }),
  }, '取消任务失败');

export const startTask = (id: number): Promise<FarmTask> =>
  request<FarmTask>(`${API_BASE}/tasks/${id}/start`, {
    method: 'POST',
    body: JSON.stringify({ idempotencyKey: idem() }),
  }, '开始作业失败');

export const completeTask = (id: number, payload: CompletePayload): Promise<FarmTask> =>
  request<FarmTask>(`${API_BASE}/tasks/${id}/complete`, {
    method: 'POST',
    body: JSON.stringify({ ...payload, idempotencyKey: payload.idempotencyKey || idem() }),
  }, '完工失败');

export const fetchTaskHistory = (id: number): Promise<TaskDispatchHistory[]> =>
  request<TaskDispatchHistory[]>(`${API_BASE}/tasks/${id}/history`, { method: 'GET' }, '加载调度历史失败');

export const previewBatchReorder = (payload: BatchReorderPayload): Promise<BatchReorderPreview> =>
  request<BatchReorderPreview>(`${API_BASE}/tasks/batch-reorder/preview`, {
    method: 'POST',
    body: JSON.stringify(payload),
  }, '批量重排预览失败');

export const confirmBatchReorder = (payload: BatchReorderPayload): Promise<BatchReorderConfirmResult> =>
  request<BatchReorderConfirmResult>(`${API_BASE}/tasks/batch-reorder/confirm`, {
    method: 'POST',
    body: JSON.stringify({ ...payload, idempotencyKey: payload.idempotencyKey || idem() }),
  }, '批量改派失败');

export const exportReport = async () => {
  return request<{ fileName: string; rows: number; status: string }>(
    `${API_BASE}/reports/work/export`,
    { method: 'GET' },
    '导出失败',
  );
};

export const saveItems = () => {
  // 持久化由后端负责，保留空实现兼容旧调用
};
