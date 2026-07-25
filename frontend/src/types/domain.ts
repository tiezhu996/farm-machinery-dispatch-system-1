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
  currentTask: string | null;
}

export interface FarmTask {
  id: number;
  taskNo: string;
  type: string;
  field: string;
  areaMu: number;
  estimatedHours: number;
  status: string;
  priority: string;
  plannedStartAt: string;
  plannedEndAt: string;
  assignedMachineCode: string | null;
  assignedDriverId: number | null;
  assignedDriverName: string | null;
  actualStartAt: string | null;
  actualEndAt: string | null;
  actualHours: number | null;
  actualAreaMu: number | null;
  notes: string | null;
  idempotencyKey: string | null;
  version: number;
  createdAt: string | null;
  updatedAt: string | null;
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

export interface AvailableMachine {
  code: string;
  name: string;
  model: string;
  horsepower: number;
  workHours: number;
  status: string;
  reason: string;
  score: number;
}

export interface AvailableDriver {
  id: number;
  name: string;
  phone: string;
  shift: string;
  restDay: string;
  rating: number;
  monthAreaMu: number;
  status: string;
  reason: string;
  score: number;
}

export interface RecommendResult {
  start: string;
  end: string;
  taskType: string | null;
  machines: AvailableMachine[];
  drivers: AvailableDriver[];
}

export interface TaskDispatchHistory {
  id: number;
  taskId: number;
  action: string;
  fromStatus: string | null;
  toStatus: string | null;
  machineCode: string | null;
  driverId: number | null;
  driverName: string | null;
  reason: string | null;
  idempotencyKey: string | null;
  operator: string;
  createdAt: string;
}

export interface TaskCreatePayload {
  taskType: string;
  fieldName: string;
  areaMu: number;
  estimatedHours: number;
  priority: string;
  plannedStartAt: string;
  plannedEndAt: string;
  notes?: string;
  idempotencyKey?: string;
}

export interface TaskUpdatePayload extends TaskCreatePayload {
  version: number;
}

export interface DispatchPayload {
  machineCode: string;
  driverId: number;
  idempotencyKey?: string;
}

export interface ReassignPayload {
  machineCode: string;
  driverId: number;
  reason?: string;
  idempotencyKey?: string;
}

export interface CancelPayload {
  reason?: string;
  idempotencyKey?: string;
}

export interface CompletePayload {
  actualHours: number;
  actualAreaMu: number;
  idempotencyKey?: string;
}

export interface ApiError {
  code: string;
  message: string;
  path?: string;
}

export interface BatchReorderPayload {
  resourceType: 'MACHINE' | 'DRIVER';
  resourceCode?: string | null;
  driverId?: number | null;
  reason?: string;
  idempotencyKey?: string;
}

export interface AffectedTaskItem {
  taskId: number;
  taskNo: string;
  taskType: string;
  field: string;
  status: string;
  plannedStart: string;
  plannedEnd: string;
  currentMachineCode: string | null;
  currentDriverId: number | null;
  currentDriverName: string | null;
  suggestedMachineCode: string | null;
  suggestedDriverId: number | null;
  suggestedDriverName: string | null;
  resolvable: boolean;
  unresolvableReason: string | null;
}

export interface BatchReorderPreview {
  resourceType: string;
  resourceIdentifier: string;
  affectedCount: number;
  affectedTasks: AffectedTaskItem[];
  conflicts: string[];
  allResolvable: boolean;
  machineAlternatives: AvailableMachine[];
  driverAlternatives: AvailableDriver[];
}

export interface BatchReorderConfirmResult {
  reassignedCount: number;
}

export const TASK_STATUS = {
  PENDING: '待派单',
  DISPATCHED: '已派单',
  WORKING: '作业中',
  COMPLETED: '已完成',
  CANCELLED: '已取消',
} as const;
