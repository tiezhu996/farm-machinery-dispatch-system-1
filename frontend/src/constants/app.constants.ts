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

export const TASK_TYPES = ['耕地', '播种', '施肥', '收割', '植保', '深松', '运输'];
export const PRIORITIES = ['高', '中', '低'];
export const DT_FORMAT = 'YYYY-MM-DD HH:mm:ss';
