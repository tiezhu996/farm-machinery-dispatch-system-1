export interface DashboardItem {
  id: string;
  title: string;
  description: string;
  status: string;
  score: number;
}

export interface Machine {
  id: string;
  code: string;
  name: string;
  model: string;
  purchasedAt: string;
  horsepower: number;
  field: string;
  status: string;
  qrCode: string;
  photoUrl: string;
  workHours: number;
  currentTask: string;
}

export interface FarmTask {
  id: string;
  type: string;
  field: string;
  areaMu: number;
  estimatedHours: number;
  status: string;
  priority: string;
  machineCode: string | null;
  driverName: string | null;
  windowStart: string;
  windowEnd: string;
  plannedWindow: string;
}

export interface DispatchLog {
  id: string;
  taskId: string;
  action: string;
  fromStatus: string | null;
  toStatus: string | null;
  machineCode: string | null;
  driverName: string | null;
  windowStart: string | null;
  windowEnd: string | null;
  detail: string;
  createdAt: string;
}

export interface Recommendation {
  machines: Machine[];
  drivers: Driver[];
}

export interface TrackPoint {
  machineCode: string;
  taskType: string;
  capturedAt: string;
  longitude: number;
  latitude: number;
  speed: number;
  fieldBoundary: string;
}

export interface WorkRecord {
  id: string;
  machineCode: string;
  driverName: string;
  workDate: string;
  taskType: string;
  actualHours: number;
  fuelLiters: number;
  areaMu: number;
  fuelCost: number;
}

export interface MaintenanceReminder {
  id: string;
  machineCode: string;
  title: string;
  dueDate: string;
  remainingHours: number;
  level: string;
  lastServiceRecord: string;
}

export interface Driver {
  id: string;
  name: string;
  licenseNo: string;
  phone: string;
  shift: string;
  restDay: string;
  monthAreaMu: number;
  rating: number;
  status: string;
}

export interface DispatchBoard {
  todayTodos: number;
  idleMachines: number;
  workingMachines: string[];
  dueMaintenance: string[];
  sevenDayAreas: number[];
  trendLabels: string[];
}

export interface FarmOverview {
  items: DashboardItem[];
  machines: Machine[];
  tasks: FarmTask[];
  tracks: TrackPoint[];
  records: WorkRecord[];
  maintenance: MaintenanceReminder[];
  drivers: Driver[];
  board: DispatchBoard;
  stats: {
    totalAreaMu: number;
    totalHours: number;
    fuelCost: number;
  };
}

/** 批量方案条目：一条待派单任务及其推荐/调整结果与预演结论。 */
export interface PlanItem {
  id: string;
  planId: string;
  taskId: string;
  taskType: string;
  field: string;
  machineCode: string | null;
  driverName: string | null;
  estimatedHours: number;
  windowStart: string | null;
  windowEnd: string | null;
  /** ok / conflict / pending */
  previewStatus: string;
  conflictReason: string | null;
}

/** 批量调度方案（生命周期：草稿/已提交/已失败/已撤销，独立于任务五态）。 */
export interface DispatchPlan {
  id: string;
  title: string;
  filterDate: string | null;
  filterField: string | null;
  status: string;
  version: number;
  expiresAt: string | null;
  failDetail: string | null;
  createdAt: string;
  updatedAt: string;
  items: PlanItem[];
}
