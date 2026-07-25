<script setup lang="ts">
import { ref, watch } from 'vue';
import { ElMessage } from 'element-plus';
import { ACTION_LABELS } from '../constants/app.constants';
import { fetchHistory } from '../services/dispatch.service';
import type { DispatchLog, FarmTask } from '../types/domain';

const props = defineProps<{ modelValue: boolean; task: FarmTask | null }>();
const emit = defineEmits<{ (e: 'update:modelValue', value: boolean): void }>();

const loading = ref(false);
const logs = ref<DispatchLog[]>([]);

watch(
  () => props.modelValue,
  async (open) => {
    if (!open) {
      return;
    }
    loading.value = true;
    try {
      logs.value = await fetchHistory(props.task?.id);
    } catch (err) {
      ElMessage.error(err instanceof Error ? err.message : '获取调度历史失败');
    } finally {
      loading.value = false;
    }
  },
);

const close = () => emit('update:modelValue', false);
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    :title="task ? `调度历史 · ${task.type} ${task.field}` : '全部调度历史'"
    width="720px"
    @update:model-value="close"
  >
    <el-table v-loading="loading" :data="logs" size="small" max-height="420">
      <el-table-column label="时间" prop="createdAt" width="170" />
      <el-table-column label="动作" width="80">
        <template #default="{ row }">{{ ACTION_LABELS[row.action] ?? row.action }}</template>
      </el-table-column>
      <el-table-column label="状态变更" width="150">
        <template #default="{ row }">
          <span v-if="row.fromStatus">{{ row.fromStatus }} → </span>{{ row.toStatus }}
        </template>
      </el-table-column>
      <el-table-column label="资源" width="180">
        <template #default="{ row }">
          <span v-if="row.machineCode">{{ row.machineCode }}</span>
          <span v-if="row.driverName"> / {{ row.driverName }}</span>
        </template>
      </el-table-column>
      <el-table-column label="说明" prop="detail" />
    </el-table>
    <el-empty v-if="!loading && !logs.length" description="暂无调度记录" />
    <template #footer>
      <el-button @click="close">关闭</el-button>
    </template>
  </el-dialog>
</template>
