<script setup lang="ts">
import { TASK_ACTIONS } from '../../constants/app.constants';
import type { FarmTask } from '../../types/domain';

defineProps<{ task: FarmTask }>();
const emit = defineEmits<{
  (e: 'action', task: FarmTask, action: string): void;
  (e: 'history', task: FarmTask): void;
}>();

function fromIso(iso: string | null): string {
  if (!iso) return '';
  return iso.replace('T', ' ').slice(0, 19);
}
</script>

<template>
  <article class="rounded-md border border-slate-200 bg-white p-3 text-sm shadow-sm">
    <div class="flex items-start justify-between gap-2">
      <strong>{{ task.type }} · {{ task.field }}</strong>
      <el-tag size="small" type="info">{{ task.priority }}</el-tag>
    </div>
    <p class="mt-1 text-slate-600">{{ task.areaMu }} 亩 · 预计 {{ task.estimatedHours }} 小时</p>
    <p class="text-slate-600">{{ fromIso(task.plannedStartAt) }} ~ {{ fromIso(task.plannedEndAt) }}</p>
    <p v-if="task.assignedMachineCode" class="mt-1 text-emerald-700">
      {{ task.assignedMachineCode }} / {{ task.assignedDriverName || '-' }}
    </p>
    <p v-else class="mt-1 text-slate-400">尚未派单</p>
    <div v-if="task.actualHours" class="text-xs text-slate-500">
      实际 {{ task.actualHours }} 小时 / {{ task.actualAreaMu }} 亩
    </div>
    <div class="mt-2 flex flex-wrap gap-1">
      <el-button
        v-for="act in (TASK_ACTIONS[task.status] || [])"
        :key="act.action"
        size="small"
        :type="act.action === 'cancel' ? 'danger' : act.action === 'complete' ? 'success' : 'primary'"
        plain
        @click="emit('action', task, act.action)"
      >{{ act.label }}</el-button>
      <el-button size="small" text @click="emit('history', task)">历史</el-button>
    </div>
  </article>
</template>
