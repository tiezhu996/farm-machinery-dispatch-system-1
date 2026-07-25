<script setup lang="ts">
import { ref, watch } from 'vue';
import { ElMessage } from 'element-plus';
import {
  dispatchTaskFull,
  fetchRecommendation,
  newIdempotencyKey,
} from '../services/dispatch.service';
import type { Driver, FarmTask, Machine } from '../types/domain';

const props = defineProps<{ modelValue: boolean; task: FarmTask | null }>();
const emit = defineEmits<{
  (e: 'update:modelValue', value: boolean): void;
  (e: 'saved'): void;
}>();

const loading = ref(false);
const submitting = ref(false);
const machines = ref<Machine[]>([]);
const drivers = ref<Driver[]>([]);
const selectedMachine = ref('');
const selectedDriver = ref('');
const isReassign = ref(false);

watch(
  () => props.modelValue,
  async (open) => {
    if (!open || !props.task) {
      return;
    }
    isReassign.value = props.task.status === '已派单' || props.task.status === '作业中';
    selectedMachine.value = props.task.machineCode ?? '';
    selectedDriver.value = props.task.driverName ?? '';
    loading.value = true;
    try {
      const rec = await fetchRecommendation(props.task.id);
      machines.value = rec.machines;
      drivers.value = rec.drivers;
      if (!machines.value.length || !drivers.value.length) {
        ElMessage.warning('该时间窗内可用资源不足，请调整时间窗或释放资源');
      }
    } catch (err) {
      ElMessage.error(err instanceof Error ? err.message : '获取推荐失败');
    } finally {
      loading.value = false;
    }
  },
);

const close = () => emit('update:modelValue', false);

const submit = async () => {
  if (!props.task) {
    return;
  }
  if (!selectedMachine.value || !selectedDriver.value) {
    ElMessage.warning('请选择农机与驾驶员');
    return;
  }
  submitting.value = true;
  try {
    await dispatchTaskFull(props.task.id, selectedMachine.value, selectedDriver.value, newIdempotencyKey());
    ElMessage.success(isReassign.value ? '改派成功' : '派单成功');
    emit('saved');
    close();
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '派单失败');
  } finally {
    submitting.value = false;
  }
};
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    :title="isReassign ? '改派任务' : '派单'"
    width="520px"
    @update:model-value="close"
  >
    <div v-if="task" class="mb-3 text-sm text-slate-600">
      {{ task.type }} · {{ task.field }} · {{ task.areaMu }} 亩 · 预计 {{ task.estimatedHours }} 小时
      <div class="text-slate-500">时间窗：{{ task.plannedWindow }}</div>
    </div>
    <el-form v-loading="loading" label-width="96px">
      <el-form-item label="可用农机">
        <el-select v-model="selectedMachine" placeholder="选择农机" class="w-full">
          <el-option
            v-for="m in machines"
            :key="m.code"
            :label="`${m.code} · ${m.name}`"
            :value="m.code"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="可用驾驶员">
        <el-select v-model="selectedDriver" placeholder="选择驾驶员" class="w-full">
          <el-option
            v-for="d in drivers"
            :key="d.id"
            :label="`${d.name} · ${d.shift} · ★${d.rating}`"
            :value="d.name"
          />
        </el-select>
      </el-form-item>
      <p class="text-xs text-slate-400">仅展示该时间窗内不冲突的空闲农机与在岗驾驶员</p>
    </el-form>
    <template #footer>
      <el-button @click="close">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="submit">
        {{ isReassign ? '确认改派' : '确认派单' }}
      </el-button>
    </template>
  </el-dialog>
</template>
