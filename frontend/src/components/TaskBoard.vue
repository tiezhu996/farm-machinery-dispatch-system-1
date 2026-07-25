<script setup lang="ts">
import { ref, reactive, computed } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import { STATUS_COLORS, TASK_TYPES, PRIORITIES } from '../constants/app.constants';
import {
  createTask,
  updateTask,
  deleteTask,
  recommendResources,
  dispatchTask,
  reassignTask,
  startTask,
  completeTask,
  cancelTask,
  fetchTaskHistory,
  generateIdempotencyKey,
} from '../services/storage.service';
import type {
  FarmTask,
  Machine,
  Driver,
  DispatchHistory,
  ResourceAvailability,
} from '../types/domain';

const props = defineProps<{ tasks: FarmTask[]; machines: Machine[]; drivers: Driver[] }>();
const emit = defineEmits<{ refresh: [] }>();

const taskDialog = ref(false);
const editingTask = ref<FarmTask | null>(null);
const taskForm = reactive({
  type: '耕地',
  field: '',
  areaMu: 0,
  estimatedHours: 0,
  priority: '中',
  plannedStart: '',
  plannedEnd: '',
});

const dispatchDialog = ref(false);
const dispatchingTask = ref<FarmTask | null>(null);
const dispatchForm = reactive({
  machineCode: '',
  driverName: '',
  plannedStart: '',
  plannedEnd: '',
  remark: '',
});
const recommended = ref<ResourceAvailability | null>(null);
const recommending = ref(false);

const historyDialog = ref(false);
const historyList = ref<DispatchHistory[]>([]);
const historyTaskTitle = ref('');

const formatWindow = (start: string | null, end: string | null) => {
  if (!start || !end) return '未排期';
  const s = start.substring(5, 16);
  const e = end.substring(5, 16);
  return `${s} ~ ${e}`;
};

const canTransition = (status: string, action: string) => {
  const transitions: Record<string, string[]> = {
    dispatch: ['待派单'],
    reassign: ['已派单', '作业中'],
    start: ['已派单'],
    complete: ['作业中', '已派单'],
    cancel: ['待派单', '已派单'],
    edit: ['待派单'],
    delete: ['待派单', '已取消'],
  };
  return transitions[action]?.includes(status) ?? false;
};

const openCreate = () => {
  editingTask.value = null;
  Object.assign(taskForm, { type: '耕地', field: '', areaMu: 0, estimatedHours: 0, priority: '中', plannedStart: '', plannedEnd: '' });
  taskDialog.value = true;
};

const openEdit = (task: FarmTask) => {
  editingTask.value = task;
  Object.assign(taskForm, {
    type: task.type,
    field: task.field,
    areaMu: task.areaMu,
    estimatedHours: task.estimatedHours,
    priority: task.priority,
    plannedStart: task.plannedStart || '',
    plannedEnd: task.plannedEnd || '',
  });
  taskDialog.value = true;
};

const saveTask = async () => {
  try {
    if (!taskForm.field.trim()) {
      ElMessage.warning('请输入地块名称');
      return;
    }
    if (taskForm.areaMu <= 0) {
      ElMessage.warning('作业面积必须大于0（单位：亩）');
      return;
    }
    if (taskForm.estimatedHours <= 0) {
      ElMessage.warning('预计工时必须大于0（单位：小时）');
      return;
    }
    const payload = {
      type: taskForm.type,
      field: taskForm.field,
      areaMu: Number(taskForm.areaMu),
      estimatedHours: Number(taskForm.estimatedHours),
      priority: taskForm.priority,
      plannedStart: taskForm.plannedStart || undefined,
      plannedEnd: taskForm.plannedEnd || undefined,
      idempotencyKey: generateIdempotencyKey(),
    };
    if (editingTask.value) {
      await updateTask(editingTask.value.id, payload);
      ElMessage.success('任务已更新');
    } else {
      await createTask(payload);
      ElMessage.success('任务已创建');
    }
    taskDialog.value = false;
    emit('refresh');
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '操作失败');
  }
};

const confirmDelete = async (task: FarmTask) => {
  try {
    await ElMessageBox.confirm(`确定删除任务「${task.type} · ${task.field}」?`, '确认删除', { type: 'warning' });
    await deleteTask(task.id);
    ElMessage.success('已删除');
    emit('refresh');
  } catch {
    // cancelled
  }
};

const openDispatch = async (task: FarmTask) => {
  dispatchingTask.value = task;
  Object.assign(dispatchForm, {
    machineCode: task.machineCode || '',
    driverName: task.driverName || '',
    plannedStart: task.plannedStart || defaultTime(8),
    plannedEnd: task.plannedEnd || defaultTime(18),
    remark: '',
  });
  recommended.value = null;
  dispatchDialog.value = true;
  await loadRecommendations();
};

const defaultTime = (hour: number) => {
  const d = new Date();
  d.setHours(hour, 0, 0, 0);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}:00`;
};

const loadRecommendations = async () => {
  if (!dispatchingTask.value || !dispatchForm.plannedStart || !dispatchForm.plannedEnd) return;
  recommending.value = true;
  try {
    recommended.value = await recommendResources(
      dispatchingTask.value.id,
      dispatchForm.plannedStart,
      dispatchForm.plannedEnd,
    );
    if (!dispatchForm.machineCode && recommended.value.availableMachines.length > 0) {
      dispatchForm.machineCode = recommended.value.availableMachines[0].code;
    }
    if (!dispatchForm.driverName && recommended.value.availableDrivers.length > 0) {
      dispatchForm.driverName = recommended.value.availableDrivers[0].name;
    }
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '推荐加载失败');
  } finally {
    recommending.value = false;
  }
};

const confirmDispatch = async () => {
  if (!dispatchingTask.value) return;
  if (!dispatchForm.machineCode) {
    ElMessage.warning('请选择农机');
    return;
  }
  if (!dispatchForm.driverName) {
    ElMessage.warning('请选择驾驶员');
    return;
  }
  try {
    const isReassign = canTransition(dispatchingTask.value.status, 'reassign');
    const fn = isReassign ? reassignTask : dispatchTask;
    const result = await fn(dispatchingTask.value.id, {
      machineCode: dispatchForm.machineCode,
      driverName: dispatchForm.driverName,
      plannedStart: dispatchForm.plannedStart,
      plannedEnd: dispatchForm.plannedEnd,
      remark: dispatchForm.remark,
      idempotencyKey: generateIdempotencyKey(),
    });
    ElMessage.success(String(result.message || '派单成功'));
    dispatchDialog.value = false;
    emit('refresh');
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '派单失败');
  }
};

const handleStart = async (task: FarmTask) => {
  try {
    const result = await startTask(task.id);
    ElMessage.success(String(result.message));
    emit('refresh');
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '操作失败');
  }
};

const handleComplete = async (task: FarmTask) => {
  try {
    await ElMessageBox.confirm(`确认「${task.type} · ${task.field}」作业已完成?`, '完工确认', { type: 'success' });
    const result = await completeTask(task.id);
    ElMessage.success(String(result.message));
    emit('refresh');
  } catch {
    // cancelled
  }
};

const handleCancel = async (task: FarmTask) => {
  try {
    const { value } = await ElMessageBox.prompt('请输入取消原因', '取消任务', {
      inputPlaceholder: '可选填',
      inputValue: '',
    });
    const result = await cancelTask(task.id, value || '调度取消');
    ElMessage.success(String(result.message));
    emit('refresh');
  } catch {
    // cancelled
  }
};

const openHistory = async (task: FarmTask) => {
  historyTaskTitle.value = `${task.type} · ${task.field}`;
  try {
    historyList.value = await fetchTaskHistory(task.id);
    historyDialog.value = true;
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '历史加载失败');
  }
};

const actionLabel: Record<string, string> = {
  新建: '新建',
  编辑: '编辑',
  派单: '派单',
  改派: '改派',
  开工: '开工',
  完工: '完工',
  取消: '取消',
};

const sortedTasks = computed(() => {
  const order = ['待派单', '已派单', '作业中', '已完成', '已取消'];
  return [...props.tasks].sort((a, b) => order.indexOf(a.status) - order.indexOf(b.status));
});
</script>

<template>
  <section class="rounded-lg border border-slate-200 bg-white p-4 shadow-sm">
    <div class="mb-3 flex items-center justify-between">
      <h2 class="text-lg font-black">作业任务调度</h2>
      <el-button type="primary" size="small" @click="openCreate">新建任务</el-button>
    </div>
    <div class="grid gap-3">
      <article v-for="task in sortedTasks" :key="task.id" class="rounded-md border border-slate-200 p-3">
        <div class="flex items-start justify-between gap-3">
          <div class="flex-1">
            <div class="flex flex-wrap items-center gap-2">
              <strong>{{ task.type }} · {{ task.field }}</strong>
              <el-tag :type="STATUS_COLORS[task.status]" size="small">{{ task.status }}</el-tag>
              <el-tag v-if="task.priority" size="small" :type="task.priority === '高' ? 'danger' : task.priority === '中' ? 'warning' : 'info'">
                {{ task.priority }}
              </el-tag>
              <span class="text-xs text-slate-400">#{{ task.id }}</span>
            </div>
            <p class="mt-1 text-sm text-slate-600">
              {{ task.areaMu }} 亩 · 预计 {{ task.estimatedHours }} 小时 · {{ formatWindow(task.plannedStart, task.plannedEnd) }}
            </p>
            <p v-if="task.machineCode || task.driverName" class="mt-1 text-sm text-emerald-700">
              {{ task.machineCode || '未分配农机' }} / {{ task.driverName || '未分配驾驶员' }}
            </p>
            <p class="mt-1 text-xs text-slate-400">创建于 {{ task.createdAt?.substring(5, 16) }}</p>
          </div>
          <div class="flex flex-wrap items-center justify-end gap-1.5">
            <el-button v-if="canTransition(task.status, 'edit')" size="small" text @click="openEdit(task)">编辑</el-button>
            <el-button v-if="canTransition(task.status, 'dispatch') || canTransition(task.status, 'reassign')" size="small" type="primary" @click="openDispatch(task)">
              {{ canTransition(task.status, 'reassign') ? '改派' : '派单' }}
            </el-button>
            <el-button v-if="canTransition(task.status, 'start')" size="small" type="success" @click="handleStart(task)">开工</el-button>
            <el-button v-if="canTransition(task.status, 'complete')" size="small" type="success" plain @click="handleComplete(task)">完工</el-button>
            <el-button v-if="canTransition(task.status, 'cancel')" size="small" type="danger" plain @click="handleCancel(task)">取消</el-button>
            <el-button size="small" text @click="openHistory(task)">历史</el-button>
            <el-button v-if="canTransition(task.status, 'delete')" size="small" text type="danger" @click="confirmDelete(task)">删除</el-button>
          </div>
        </div>
      </article>
      <p v-if="!sortedTasks.length" class="py-8 text-center text-sm text-slate-400">暂无任务，点击右上角新建</p>
    </div>

    <!-- Task Create/Edit Dialog -->
    <el-dialog v-model="taskDialog" :title="editingTask ? '编辑任务' : '新建任务'" width="520px">
      <el-form label-position="top" class="space-y-3">
        <div class="grid grid-cols-2 gap-3">
          <el-form-item label="作业类型">
            <el-select v-model="taskForm.type" class="w-full">
              <el-option v-for="t in TASK_TYPES" :key="t" :label="t" :value="t" />
            </el-select>
          </el-form-item>
          <el-form-item label="优先级">
            <el-select v-model="taskForm.priority" class="w-full">
              <el-option v-for="p in PRIORITIES" :key="p" :label="p" :value="p" />
            </el-select>
          </el-form-item>
        </div>
        <el-form-item label="作业地块">
          <el-input v-model="taskForm.field" placeholder="如：北岭1号田" />
        </el-form-item>
        <div class="grid grid-cols-2 gap-3">
          <el-form-item label="作业面积（亩）">
            <el-input-number v-model="taskForm.areaMu" :min="0.1" :precision="1" :step="10" class="w-full" />
          </el-form-item>
          <el-form-item label="预计工时（小时）">
            <el-input-number v-model="taskForm.estimatedHours" :min="0.1" :precision="1" :step="1" class="w-full" />
          </el-form-item>
        </div>
        <div class="grid grid-cols-2 gap-3">
          <el-form-item label="计划开始">
            <el-input v-model="taskForm.plannedStart" placeholder="YYYY-MM-DD HH:mm:ss" />
          </el-form-item>
          <el-form-item label="计划结束">
            <el-input v-model="taskForm.plannedEnd" placeholder="YYYY-MM-DD HH:mm:ss" />
          </el-form-item>
        </div>
      </el-form>
      <template #footer>
        <el-button @click="taskDialog = false">取消</el-button>
        <el-button type="primary" @click="saveTask">{{ editingTask ? '保存' : '创建' }}</el-button>
      </template>
    </el-dialog>

    <!-- Dispatch Dialog -->
    <el-dialog v-model="dispatchDialog" :title="canTransition(dispatchingTask?.status || '', 'reassign') ? '改派资源' : '派单确认'" width="620px">
      <div v-if="dispatchingTask" class="space-y-4">
        <div class="rounded bg-slate-50 p-3 text-sm">
          <strong>{{ dispatchingTask.type }} · {{ dispatchingTask.field }}</strong>
          <span class="ml-2 text-slate-500">{{ dispatchingTask.areaMu }}亩 / {{ dispatchingTask.estimatedHours }}小时</span>
        </div>

        <div class="grid grid-cols-2 gap-3">
          <el-form-item label="计划开始">
            <el-input v-model="dispatchForm.plannedStart" placeholder="YYYY-MM-DD HH:mm:ss" @blur="loadRecommendations" />
          </el-form-item>
          <el-form-item label="计划结束">
            <el-input v-model="dispatchForm.plannedEnd" placeholder="YYYY-MM-DD HH:mm:ss" @blur="loadRecommendations" />
          </el-form-item>
        </div>

        <div>
          <div class="mb-2 flex items-center justify-between">
            <span class="text-sm font-medium">可用农机推荐</span>
            <el-button size="small" text :loading="recommending" @click="loadRecommendations">刷新推荐</el-button>
          </div>
          <el-radio-group v-model="dispatchForm.machineCode" class="flex flex-wrap gap-2">
            <el-radio v-for="m in (recommended?.availableMachines || [])" :key="m.code" :value="m.code" border size="small">
              {{ m.code }} {{ m.name }} ({{ m.workHours }}h)
            </el-radio>
          </el-radio-group>
          <p v-if="recommended && !recommended.availableMachines.length" class="text-xs text-red-500">当前时间窗无可用农机</p>
        </div>

        <div>
          <span class="mb-2 block text-sm font-medium">可用驾驶员推荐</span>
          <el-radio-group v-model="dispatchForm.driverName" class="flex flex-wrap gap-2">
            <el-radio v-for="d in (recommended?.availableDrivers || [])" :key="d.name" :value="d.name" border size="small">
              {{ d.name }} ⭐{{ d.rating }} ({{ d.shift }})
            </el-radio>
          </el-radio-group>
          <p v-if="recommended && !recommended.availableDrivers.length" class="text-xs text-red-500">当前时间窗无可用驾驶员</p>
        </div>

        <el-form-item label="备注">
          <el-input v-model="dispatchForm.remark" type="textarea" :rows="2" placeholder="可选" />
        </el-form-item>
      </div>
      <template #footer>
        <el-button @click="dispatchDialog = false">取消</el-button>
        <el-button type="primary" @click="confirmDispatch">确认派单</el-button>
      </template>
    </el-dialog>

    <!-- History Dialog -->
    <el-dialog v-model="historyDialog" :title="`调度历史 - ${historyTaskTitle}`" width="600px">
      <el-timeline v-if="historyList.length">
        <el-timeline-item v-for="h in historyList" :key="h.id" :timestamp="h.createdAt?.substring(0, 19)" placement="top">
          <div class="flex items-center gap-2">
            <el-tag size="small">{{ actionLabel[h.action] || h.action }}</el-tag>
            <span v-if="h.fromStatus" class="text-xs text-slate-500">{{ h.fromStatus }} →</span>
            <el-tag :type="STATUS_COLORS[h.toStatus]" size="small">{{ h.toStatus }}</el-tag>
          </div>
          <p v-if="h.machineCode || h.driverName" class="mt-1 text-xs text-emerald-700">
            {{ h.machineCode || '-' }} / {{ h.driverName || '-' }}
          </p>
          <p v-if="h.remark" class="mt-1 text-xs text-slate-600">{{ h.remark }}</p>
          <p class="mt-0.5 text-xs text-slate-400">操作人：{{ h.operator }}</p>
        </el-timeline-item>
      </el-timeline>
      <p v-else class="py-6 text-center text-sm text-slate-400">暂无历史记录</p>
    </el-dialog>
  </section>
</template>
