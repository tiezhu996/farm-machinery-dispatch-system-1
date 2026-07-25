<script setup lang="ts">
import { ref } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import { STATUS_COLORS } from '../constants/app.constants';
import {
  cancelTask,
  completeTask,
  newIdempotencyKey,
  startTask,
} from '../services/dispatch.service';
import type { FarmTask } from '../types/domain';
import DispatchDialog from './DispatchDialog.vue';
import HistoryDialog from './HistoryDialog.vue';
import TaskEditorDialog from './TaskEditorDialog.vue';

defineProps<{ tasks: FarmTask[] }>();
const emit = defineEmits<{ (e: 'changed'): void }>();

const editorVisible = ref(false);
const dispatchVisible = ref(false);
const historyVisible = ref(false);
const activeTask = ref<FarmTask | null>(null);
const busyId = ref('');

const openCreate = () => {
  activeTask.value = null;
  editorVisible.value = true;
};

const openEdit = (task: FarmTask) => {
  activeTask.value = task;
  editorVisible.value = true;
};

const openDispatch = (task: FarmTask) => {
  activeTask.value = task;
  dispatchVisible.value = true;
};

const openHistory = (task: FarmTask | null) => {
  activeTask.value = task;
  historyVisible.value = true;
};

const onSaved = () => emit('changed');

const runAction = async (task: FarmTask, fn: () => Promise<unknown>, okMsg: string) => {
  busyId.value = task.id;
  try {
    await fn();
    ElMessage.success(okMsg);
    emit('changed');
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '操作失败');
  } finally {
    busyId.value = '';
  }
};

const handleStart = (task: FarmTask) =>
  runAction(task, () => startTask(task.id, newIdempotencyKey()), '任务已开工');

const handleComplete = (task: FarmTask) =>
  runAction(task, () => completeTask(task.id, newIdempotencyKey()), '任务已完成');

const handleCancel = async (task: FarmTask) => {
  try {
    const { value } = await ElMessageBox.prompt('请输入取消原因', '取消任务', {
      confirmButtonText: '确认取消',
      cancelButtonText: '返回',
      inputValue: '计划调整',
    });
    await runAction(task, () => cancelTask(task.id, value || '计划调整', newIdempotencyKey()), '任务已取消');
  } catch {
    // 用户放弃取消
  }
};
</script>

<template>
  <section class="rounded-lg border border-slate-200 bg-white p-4 shadow-sm">
    <div class="mb-3 flex items-center justify-between">
      <h2 class="text-lg font-black">作业任务调度</h2>
      <div class="flex gap-2">
        <el-button size="small" @click="openHistory(null)">调度历史</el-button>
        <el-button size="small" type="primary" @click="openCreate">新建任务</el-button>
      </div>
    </div>

    <div class="grid gap-3">
      <article
        v-for="task in tasks"
        :key="task.id"
        class="rounded-md border border-slate-200 p-3"
      >
        <div class="flex items-start justify-between gap-3">
          <div class="min-w-0">
            <div class="flex items-center gap-2">
              <strong>{{ task.type }} · {{ task.field }}</strong>
              <el-tag :type="STATUS_COLORS[task.status]" size="small">{{ task.status }}</el-tag>
              <el-tag size="small" effect="plain">{{ task.priority }}</el-tag>
            </div>
            <p class="mt-1 text-sm text-slate-600">
              {{ task.areaMu }} 亩 · 预计 {{ task.estimatedHours }} 小时 · {{ task.plannedWindow }}
            </p>
            <p v-if="task.machineCode" class="mt-1 text-sm text-emerald-700">
              已指派 {{ task.machineCode }} / {{ task.driverName }}
            </p>
          </div>
        </div>

        <div class="mt-3 flex flex-wrap gap-2">
          <template v-if="task.status === '待派单'">
            <el-button size="small" @click="openEdit(task)">编辑</el-button>
            <el-button size="small" type="primary" :loading="busyId === task.id" @click="openDispatch(task)">
              派单
            </el-button>
            <el-button size="small" type="danger" plain :loading="busyId === task.id" @click="handleCancel(task)">
              取消
            </el-button>
          </template>

          <template v-else-if="task.status === '已派单'">
            <el-button size="small" @click="openEdit(task)">编辑</el-button>
            <el-button size="small" @click="openDispatch(task)">改派</el-button>
            <el-button size="small" type="success" :loading="busyId === task.id" @click="handleStart(task)">
              开工
            </el-button>
            <el-button size="small" type="danger" plain :loading="busyId === task.id" @click="handleCancel(task)">
              取消
            </el-button>
          </template>

          <template v-else-if="task.status === '作业中'">
            <el-button size="small" @click="openDispatch(task)">改派</el-button>
            <el-button size="small" type="success" :loading="busyId === task.id" @click="handleComplete(task)">
              完工
            </el-button>
            <el-button size="small" type="danger" plain :loading="busyId === task.id" @click="handleCancel(task)">
              取消
            </el-button>
          </template>

          <el-button size="small" text @click="openHistory(task)">历史</el-button>
        </div>
      </article>
    </div>

    <TaskEditorDialog v-model="editorVisible" :task="activeTask" @saved="onSaved" />
    <DispatchDialog v-model="dispatchVisible" :task="activeTask" @saved="onSaved" />
    <HistoryDialog v-model="historyVisible" :task="activeTask" />
  </section>
</template>
