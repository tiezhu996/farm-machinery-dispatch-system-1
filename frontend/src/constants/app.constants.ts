export const APP_NAME = '农机调度管理系统';
export const API_BASE = '/api';

export const STATUS_COLORS: Record<string, 'success' | 'warning' | 'danger' | 'info' | 'primary'> = {
  空闲: 'success',
  作业中: 'warning',
  维修中: 'danger',
  待派单: 'info',
  已派单: 'primary',
  已完成: 'success',
  已取消: 'info',
  可派单: 'success',
  在岗: 'success',
  休息: 'info',
};

export const TASK_ACTIONS: Record<string, { label: string; action: string }[]> = {
  待派单: [
    { label: '推荐资源并派单', action: 'dispatch' },
    { label: '编辑', action: 'edit' },
    { label: '取消', action: 'cancel' },
  ],
  已派单: [
    { label: '开始作业', action: 'start' },
    { label: '改派', action: 'reassign' },
    { label: '取消', action: 'cancel' },
  ],
  作业中: [
    { label: '完工', action: 'complete' },
    { label: '改派', action: 'reassign' },
    { label: '取消', action: 'cancel' },
  ],
  已完成: [],
  已取消: [],
};

export const HISTORY_ACTION_LABELS: Record<string, string> = {
  CREATE: '建单',
  EDIT: '编辑',
  DISPATCH: '派单',
  REASSIGN: '改派',
  CANCEL: '取消',
  START: '开始作业',
  COMPLETE: '完工',
};
