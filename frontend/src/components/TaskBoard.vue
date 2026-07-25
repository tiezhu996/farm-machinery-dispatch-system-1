<script setup lang="ts">
import { computed, ref } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import { STATUS_COLORS } from '../constants/app.constants';
import { AppException } from '../errors/AppException';
import {
  cancelTask,
  completeTask,
  createTask,
  dispatchTask,
  reassignTask,
  startTask,
  updateTask,
} from '../services/storage.service';
import type { FarmTask } from '../types/domain';
import TaskCard from './task/TaskCard.vue';
import TaskFormDialog from './task/TaskFormDialog.vue';
import DispatchDialog from './task/DispatchDialog.vue';
import CompleteDialog from './task/CompleteDialog.vue';
import TaskHistoryDrawer from './task/TaskHistoryDrawer.vue';

const props = defineProps<{ tasks: FarmTask[] }>();
const emit = defineEmits<{ (e: 'changed'): void }>();

const formVisible = ref(false);
const editing = ref<FarmTask | null>(null);
const dispatchVisible = ref(false);
const dispatchMode = ref<'dispatch' | 'reassign'>('dispatch');
const dispatchTarget = ref<FarmTask | null>(null);
const completeVisible = ref(false);
const completeTarget = ref<FarmTask | null>(null);
const historyVisible = ref(false);
const historyTarget = ref<FarmTask | null>(null);

const formRef = ref<InstanceType<typeof TaskFormDialog>>();
const dispatchRef = ref<InstanceType<typeof DispatchDialog>>();
const completeRef = ref<InstanceType<typeof CompleteDialog>>();

const grouped = computed(() => {
  const order = ['待派单', '已派单', '作业中', '已完成', '已取消'];
  const map = new Map<string, FarmTask[]>();
  order.forEach((s) => map.set(s, []));
  for (const t of props.tasks) {
    if (!map.has(t.status)) map.set(t.status, []);
    map.get(t.status)!.push(t);
  }
  return order.map((status) => ({ status, items: map.get(status) || [] }));
});

async function notifyError(err: unknown, fallback: string) {
  if (err instanceof AppException) ElMessage.error(err.message);
  else if (err instanceof Error) ElMessage.error(err.message || fallback);
  else ElMessage.error(fallback);
}

function openCreate() {
  editing.value = null;
  formVisible.value = true;
}

function openEdit(task: FarmTask) {
  editing.value = task;
  formVisible.value = true;
}

async function submitForm(payload: {
  taskType: string; fieldName: string; areaMu: number; estimatedHours: number;
  priority: string; plannedStartAt: string; plannedEndAt: string; notes: string; version?: number;
}) {
  try {
    if (editing.value) {
      await updateTask(editing.value.id, { ...payload, version: editing.value.version });
      ElMessage.success('任务已更新');
    } else {
      await createTask(payload);
      ElMessage.success('任务已创建');
    }
    formVisible.value = false;
    emit('changed');
  } catch (err) {
    formRef.value?.resetSubmitting();
    await notifyError(err, '保存任务失败');
  }
}

function openDispatch(task: FarmTask) {
  dispatchTarget.value = task;
  dispatchMode.value = 'dispatch';
  dispatchVisible.value = true;
}

function openReassign(task: FarmTask) {
  dispatchTarget.value = task;
  dispatchMode.value = 'reassign';
  dispatchVisible.value = true;
}

async function confirmDispatch(payload: { machineCode: string; driverId: number }) {
  if (!dispatchTarget.value) return;
  try {
    if (dispatchMode.value === 'reassign') {
      await reassignTask(dispatchTarget.value.id, { machineCode: payload.machineCode, driverId: payload.driverId, reason: '调度员改派' });
      ElMessage.success('已改派');
    } else {
      await dispatchTask(dispatchTarget.value.id, { machineCode: payload.machineCode, driverId: payload.driverId });
      ElMessage.success('派单成功');
    }
    dispatchVisible.value = false;
    emit('changed');
  } catch (err) {
    dispatchRef.value?.resetSubmitting();
    await notifyError(err, '派单失败');
  }
}

async function handleAction(task: FarmTask, action: string) {
  try {
    if (action === 'edit') return openEdit(task);
    if (action === 'dispatch') return openDispatch(task);
    if (action === 'reassign') return openReassign(task);
    if (action === 'start') {
      await startTask(task.id);
      ElMessage.success('已开始作业');
      emit('changed');
      return;
    }
    if (action === 'cancel') {
      const { value } = await ElMessageBox.prompt('请输入取消原因（可留空）', '取消任务', {
        confirmButtonText: '确认取消', cancelButtonText: '返回',
        inputPlaceholder: '例如：天气原因 / 用户撤销', inputValue: '',
      });
      await cancelTask(task.id, { reason: value || undefined });
      ElMessage.success('任务已取消');
      emit('changed');
      return;
    }
    if (action === 'complete') {
      completeTarget.value = task;
      completeVisible.value = true;
    }
  } catch (err) {
    if (err === 'cancel' || (err as { message?: string })?.message === 'cancel') return;
    await notifyError(err, '操作失败');
  }
}

async function submitComplete(payload: { actualHours: number; actualAreaMu: number }) {
  if (!completeTarget.value) return;
  try {
    await completeTask(completeTarget.value.id, payload);
    ElMessage.success('已完工');
    completeVisible.value = false;
    emit('changed');
  } catch (err) {
    completeRef.value?.resetSubmitting();
    await notifyError(err, '完工失败');
  }
}

function openHistory(task: FarmTask) {
  historyTarget.value = task;
  historyVisible.value = true;
}
</script>

<template>
  <section class="rounded-lg border border-slate-200 bg-white p-4 shadow-sm">
    <div class="mb-3 flex items-center justify-between">
      <h2 class="text-lg font-black">作业任务调度</h2>
      <el-button type="primary" size="small" @click="openCreate">新建任务</el-button>
    </div>

    <div class="grid gap-4 md:grid-cols-3 xl:grid-cols-5">
      <div v-for="col in grouped" :key="col.status" class="rounded-md bg-slate-50 p-2">
        <div class="mb-2 flex items-center justify-between px-1">
          <div class="flex items-center gap-2">
            <el-tag :type="STATUS_COLORS[col.status]" size="small">{{ col.status }}</el-tag>
            <span class="text-xs text-slate-500">{{ col.items.length }}</span>
          </div>
        </div>
        <div class="space-y-2">
          <TaskCard
            v-for="task in col.items"
            :key="task.id"
            :task="task"
            @action="handleAction"
            @history="openHistory"
          />
          <p v-if="col.items.length === 0" class="py-4 text-center text-xs text-slate-400">暂无任务</p>
        </div>
      </div>
    </div>

    <TaskFormDialog
      ref="formRef"
      v-model="formVisible"
      :editing="editing"
      @submit="submitForm"
    />
    <DispatchDialog
      ref="dispatchRef"
      v-model="dispatchVisible"
      :task="dispatchTarget"
      :mode="dispatchMode"
      @confirm="confirmDispatch"
    />
    <CompleteDialog
      ref="completeRef"
      v-model="completeVisible"
      :task="completeTarget"
      @submit="submitComplete"
    />
    <TaskHistoryDrawer v-model="historyVisible" :task="historyTarget" />
  </section>
</template>
