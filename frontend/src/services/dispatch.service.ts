import { API_BASE } from '../constants/app.constants';
import { AppException } from '../errors/AppException';
import { logger } from '../logger/logger';
import type { DispatchLog, DispatchPlan, FarmTask, Recommendation } from '../types/domain';

/** 统一解析后端错误响应，抛出携带业务码与消息的异常。 */
const parseError = async (response: Response, fallbackCode: string, fallbackMsg: string): Promise<never> => {
  let code = fallbackCode;
  let message = fallbackMsg;
  try {
    const body = await response.json();
    if (body?.code) {
      code = body.code;
    }
    if (body?.message) {
      message = body.message;
    }
  } catch {
    // 忽略解析失败，使用兜底文案
  }
  logger.error('dispatch request failed', response.status, code, message);
  throw new AppException(code, message);
};

const postJson = async <T>(url: string, body: unknown, code: string, msg: string): Promise<T> => {
  const response = await fetch(url, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body ?? {}),
  });
  if (!response.ok) {
    return parseError(response, code, msg);
  }
  return response.json() as Promise<T>;
};

/** 生成幂等键：同一操作重复提交时可复用，避免重复派单。 */
export const newIdempotencyKey = (): string =>
  `${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;

export const createTask = (payload: Partial<FarmTask>): Promise<FarmTask> =>
  postJson(`${API_BASE}/tasks`, payload, 'CREATE_FAILED', '新建任务失败');

export const updateTask = async (id: string, payload: Partial<FarmTask>): Promise<FarmTask> => {
  const response = await fetch(`${API_BASE}/tasks/${id}`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(payload),
  });
  if (!response.ok) {
    return parseError(response, 'UPDATE_FAILED', '编辑任务失败');
  }
  return response.json() as Promise<FarmTask>;
};

export const fetchRecommendation = async (id: string): Promise<Recommendation> => {
  const response = await fetch(`${API_BASE}/tasks/${id}/recommendation`);
  if (!response.ok) {
    return parseError(response, 'RECOMMEND_FAILED', '获取推荐失败');
  }
  return response.json() as Promise<Recommendation>;
};

export const dispatchTaskFull = (
  id: string,
  machineCode: string,
  driverName: string,
  idempotencyKey: string,
): Promise<FarmTask> =>
  postJson(`${API_BASE}/tasks/${id}/dispatch`, { machineCode, driverName, idempotencyKey },
    'DISPATCH_FAILED', '派单失败');

export const startTask = (id: string, idempotencyKey: string): Promise<FarmTask> =>
  postJson(`${API_BASE}/tasks/${id}/start`, { idempotencyKey }, 'START_FAILED', '开工失败');

export const completeTask = (id: string, idempotencyKey: string): Promise<FarmTask> =>
  postJson(`${API_BASE}/tasks/${id}/complete`, { idempotencyKey }, 'COMPLETE_FAILED', '完工失败');

export const cancelTask = (id: string, reason: string, idempotencyKey: string): Promise<FarmTask> =>
  postJson(`${API_BASE}/tasks/${id}/cancel`, { reason, idempotencyKey }, 'CANCEL_FAILED', '取消失败');

export const fetchHistory = async (taskId?: string): Promise<DispatchLog[]> => {
  const url = taskId ? `${API_BASE}/dispatch/history?taskId=${taskId}` : `${API_BASE}/dispatch/history`;
  const response = await fetch(url);
  if (!response.ok) {
    return parseError(response, 'HISTORY_FAILED', '获取调度历史失败');
  }
  return response.json() as Promise<DispatchLog[]>;
};

// ---------------- 批量调度方案 ----------------

/** 生成方案提交幂等键（commit_key）：同一提交重放安全，作用域派单每任务只落一次。 */
export const newCommitKey = (): string =>
  `plan-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;

/** 按 taskIds 或 日期/地块过滤创建草稿方案，后端会自动预演推荐/冲突/工时。 */
export const createPlan = (payload: {
  title?: string;
  taskIds?: string[];
  filterDate?: string;
  filterField?: string;
}): Promise<DispatchPlan> =>
  postJson(`${API_BASE}/plans`, payload, 'PLAN_CREATE_FAILED', '创建批量方案失败');

export const listPlans = async (): Promise<DispatchPlan[]> => {
  const response = await fetch(`${API_BASE}/plans`);
  if (!response.ok) {
    return parseError(response, 'PLAN_LIST_FAILED', '获取方案列表失败');
  }
  return response.json() as Promise<DispatchPlan[]>;
};

export const getPlan = async (planId: string): Promise<DispatchPlan> => {
  const response = await fetch(`${API_BASE}/plans/${planId}`);
  if (!response.ok) {
    return parseError(response, 'PLAN_GET_FAILED', '获取方案详情失败');
  }
  return response.json() as Promise<DispatchPlan>;
};

export const previewPlan = (planId: string): Promise<DispatchPlan> =>
  postJson(`${API_BASE}/plans/${planId}/preview`, {}, 'PLAN_PREVIEW_FAILED', '预演失败');

/** 人工调整某条目的农机/驾驶员指派，后端会重新预演刷新冲突。 */
export const adjustPlanItem = (
  planId: string,
  taskId: string,
  machineCode: string | null,
  driverName: string | null,
): Promise<DispatchPlan> =>
  postJsonPut(`${API_BASE}/plans/${planId}/items/${taskId}`, { machineCode, driverName },
    'PLAN_ADJUST_FAILED', '调整方案失败');

/** 原子提交方案：携带 version 做并发陈旧校验、commitKey 做作用域幂等。 */
export const commitPlan = (planId: string, version: number, commitKey: string): Promise<DispatchPlan> =>
  postJson(`${API_BASE}/plans/${planId}/commit`, { version, commitKey },
    'PLAN_COMMIT_FAILED', '提交方案失败');

export const cancelPlan = (planId: string, version: number, reason: string): Promise<DispatchPlan> =>
  postJson(`${API_BASE}/plans/${planId}/cancel`, { version, reason },
    'PLAN_CANCEL_FAILED', '撤销方案失败');

const postJsonPut = async <T>(url: string, body: unknown, code: string, msg: string): Promise<T> => {
  const response = await fetch(url, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body ?? {}),
  });
  if (!response.ok) {
    return parseError(response, code, msg);
  }
  return response.json() as Promise<T>;
};
