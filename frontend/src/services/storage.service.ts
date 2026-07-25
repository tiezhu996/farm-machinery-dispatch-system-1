import { API_BASE } from '../constants/app.constants';
import { AppException } from '../errors/AppException';
import { logger } from '../logger/logger';
import type {
  DashboardItem,
  DispatchHistory,
  DispatchRequest,
  FarmOverview,
  FarmTask,
  ResourceAvailability,
  TaskRequest,
} from '../types/domain';

async function handleResponse<T>(response: Response): Promise<T> {
  if (!response.ok) {
    let message = '请求失败';
    try {
      const err = await response.json();
      message = err.message || message;
    } catch {
      // ignore parse error
    }
    logger.error('api request failed', response.status, message);
    throw new AppException(`API_${response.status}`, message);
  }
  return response.json() as Promise<T>;
}

export const fetchFarmOverview = async (): Promise<FarmOverview> => {
  const response = await fetch(`${API_BASE}/dashboard/overview`);
  if (!response.ok) {
    logger.error('overview request failed', response.status);
    throw new AppException('OVERVIEW_FAILED', '无法加载农机调度看板数据');
  }
  return response.json() as Promise<FarmOverview>;
};

export const fetchTasks = async (): Promise<FarmTask[]> => {
  const response = await fetch(`${API_BASE}/tasks`);
  return handleResponse<FarmTask[]>(response);
};

export const fetchTask = async (id: number): Promise<FarmTask> => {
  const response = await fetch(`${API_BASE}/tasks/${id}`);
  return handleResponse<FarmTask>(response);
};

export const createTask = async (req: TaskRequest): Promise<FarmTask> => {
  const response = await fetch(`${API_BASE}/tasks`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(req),
  });
  return handleResponse<FarmTask>(response);
};

export const updateTask = async (id: number, req: TaskRequest): Promise<FarmTask> => {
  const response = await fetch(`${API_BASE}/tasks/${id}`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(req),
  });
  return handleResponse<FarmTask>(response);
};

export const deleteTask = async (id: number): Promise<{ message: string }> => {
  const response = await fetch(`${API_BASE}/tasks/${id}`, { method: 'DELETE' });
  return handleResponse<{ message: string }>(response);
};

export const recommendResources = async (
  taskId: number,
  start: string,
  end: string,
): Promise<ResourceAvailability> => {
  const params = new URLSearchParams({ start, end });
  const response = await fetch(`${API_BASE}/tasks/${taskId}/recommend?${params}`);
  return handleResponse<ResourceAvailability>(response);
};

export const dispatchTask = async (taskId: number, req: DispatchRequest): Promise<Record<string, unknown>> => {
  const response = await fetch(`${API_BASE}/tasks/${taskId}/dispatch`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(req),
  });
  return handleResponse<Record<string, unknown>>(response);
};

export const reassignTask = async (taskId: number, req: DispatchRequest): Promise<Record<string, unknown>> => {
  const response = await fetch(`${API_BASE}/tasks/${taskId}/reassign`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(req),
  });
  return handleResponse<Record<string, unknown>>(response);
};

export const startTask = async (taskId: number): Promise<Record<string, unknown>> => {
  const response = await fetch(`${API_BASE}/tasks/${taskId}/start`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ idempotencyKey: generateIdempotencyKey() }),
  });
  return handleResponse<Record<string, unknown>>(response);
};

export const completeTask = async (taskId: number): Promise<Record<string, unknown>> => {
  const response = await fetch(`${API_BASE}/tasks/${taskId}/complete`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ idempotencyKey: generateIdempotencyKey() }),
  });
  return handleResponse<Record<string, unknown>>(response);
};

export const cancelTask = async (taskId: number, remark?: string): Promise<Record<string, unknown>> => {
  const response = await fetch(`${API_BASE}/tasks/${taskId}/cancel`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ remark: remark || '', idempotencyKey: generateIdempotencyKey() }),
  });
  return handleResponse<Record<string, unknown>>(response);
};

export const fetchTaskHistory = async (taskId: number): Promise<DispatchHistory[]> => {
  const response = await fetch(`${API_BASE}/tasks/${taskId}/history`);
  return handleResponse<DispatchHistory[]>(response);
};

export const saveItems = (items: DashboardItem[]) => {
  localStorage.setItem('cyfarmsched.items', JSON.stringify(items));
};

export const generateIdempotencyKey = (): string => {
  return `${Date.now()}-${Math.random().toString(36).substring(2, 9)}`;
};
