<script setup lang="ts">
import { ref, watch } from 'vue';
import { HISTORY_ACTION_LABELS } from '../../constants/app.constants';
import { fetchTaskHistory } from '../../services/storage.service';
import type { FarmTask, TaskDispatchHistory } from '../../types/domain';

const props = defineProps<{
  modelValue: boolean;
  task: FarmTask | null;
}>();
const emit = defineEmits<{ (e: 'update:modelValue', v: boolean): void }>();

const historyList = ref<TaskDispatchHistory[]>([]);
const loading = ref(false);

function fromIso(iso: string | null): string { return iso ? iso.replace('T', ' ').slice(0, 19) : ''; }

watch(() => props.modelValue, async (v) => {
  if (v && props.task) {
    historyList.value = [];
    loading.value = true;
    try {
      historyList.value = await fetchTaskHistory(props.task.id);
    } finally {
      loading.value = false;
    }
  }
});
</script>

<template>
  <el-drawer
    :model-value="modelValue"
    title="调度历史"
    size="420px"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <div v-loading="loading">
      <p v-if="task" class="mb-3 text-sm text-slate-600">
        {{ task.taskNo }} · {{ task.type }} · {{ task.field }}
      </p>
      <el-timeline v-if="historyList.length">
        <el-timeline-item
          v-for="h in historyList"
          :key="h.id"
          :timestamp="fromIso(h.createdAt)"
          :type="h.toStatus === '已取消' ? 'danger' : h.toStatus === '已完成' ? 'success' : 'primary'"
        >
          <p class="text-sm">
            <strong>{{ HISTORY_ACTION_LABELS[h.action] || h.action }}</strong>
            <span v-if="h.fromStatus || h.toStatus" class="ml-1 text-slate-500">
              {{ h.fromStatus || '—' }} → {{ h.toStatus }}
            </span>
          </p>
          <p v-if="h.machineCode" class="text-xs text-slate-600">
            农机 {{ h.machineCode }}<span v-if="h.driverName"> / 驾驶员 {{ h.driverName }}</span>
          </p>
          <p v-if="h.reason" class="text-xs text-slate-500">原因：{{ h.reason }}</p>
          <p class="text-xs text-slate-400">操作人：{{ h.operator }}</p>
        </el-timeline-item>
      </el-timeline>
      <p v-else class="text-sm text-slate-400">暂无历史记录</p>
    </div>
  </el-drawer>
</template>
