export const APP_NAME = '农机调度管理系统';
export const API_BASE = '/api';
export const STATUS_COLORS: Record<string, string> = {
  空闲: 'success',
  作业中: 'warning',
  维修中: 'danger',
  待派单: 'info',
  已派单: 'warning',
  已完成: 'success',
  已取消: 'info',
};

// 统一任务状态
export const TASK_STATUSES = ['待派单', '已派单', '作业中', '已完成', '已取消'] as const;

// 调度动作中文标签
export const ACTION_LABELS: Record<string, string> = {
  CREATE: '新建',
  UPDATE: '编辑',
  DISPATCH: '派单',
  REASSIGN: '改派',
  START: '开工',
  COMPLETE: '完工',
  CANCEL: '取消',
};
