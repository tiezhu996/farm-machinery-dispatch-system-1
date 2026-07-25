<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import { STATUS_COLORS } from '../../constants/app.constants';
import { recommendForTask } from '../../services/storage.service';
import type { AvailableDriver, AvailableMachine, FarmTask, RecommendResult } from '../../types/domain';

const props = defineProps<{
  modelValue: boolean;
  task: FarmTask | null;
  mode: 'dispatch' | 'reassign';
}>();
const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void;
  (e: 'confirm', payload: { machineCode: string; driverId: number }): void;
}>();

const recommend = ref<RecommendResult | null>(null);
const loading = ref(false);
const submitting = ref(false);
const selectedMachine = ref('');
const selectedDriver = ref<number | null>(null);

function fromIso(iso: string | null): string { return iso ? iso.replace('T', ' ').slice(0, 19) : ''; }

const windowText = computed(() => {
  if (!recommend.value) return '';
  return `${fromIso(recommend.value.start)} ~ ${fromIso(recommend.value.end)}`;
});

watch(() => props.modelValue, async (v) => {
  if (v && props.task) {
    recommend.value = null;
    selectedMachine.value = props.mode === 'reassign' ? (props.task.assignedMachineCode || '') : '';
    selectedDriver.value = props.mode === 'reassign' ? props.task.assignedDriverId : null;
    loading.value = true;
    try {
      recommend.value = await recommendForTask(props.task.id);
    } finally {
      loading.value = false;
    }
  }
});

function close() { emit('update:modelValue', false); }

function confirm() {
  if (!selectedMachine.value || !selectedDriver.value) return;
  submitting.value = true;
  emit('confirm', { machineCode: selectedMachine.value, driverId: selectedDriver.value });
}

defineExpose({ resetSubmitting: () => (submitting.value = false) });

function isMachineDisabled(m: AvailableMachine) { return m.status === '维修中'; }
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    :title="mode === 'reassign' ? '改派资源' : '选择资源并派单'"
    width="640px"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <div v-loading="loading">
      <p v-if="task" class="mb-3 text-sm text-slate-600">
        任务：{{ task.type }} · {{ task.field }} · {{ task.areaMu }} 亩，时间窗 {{ windowText }}
      </p>
      <div class="grid gap-3 md:grid-cols-2">
        <div>
          <h3 class="mb-2 text-sm font-bold">可用农机</h3>
          <div class="max-h-56 space-y-2 overflow-auto pr-1">
            <div
              v-for="m in (recommend?.machines || [])"
              :key="m.code"
              class="cursor-pointer rounded border p-2 text-sm"
              :class="selectedMachine === m.code ? 'border-emerald-500 bg-emerald-50' : 'border-slate-200 hover:border-emerald-300'"
              :style="isMachineDisabled(m) ? 'opacity:.5;cursor:not-allowed' : ''"
              @click="!isMachineDisabled(m) && (selectedMachine = m.code)"
            >
              <div class="flex items-center justify-between">
                <strong>{{ m.code }} {{ m.name }}</strong>
                <el-tag size="small" :type="STATUS_COLORS[m.status]">{{ m.status }}</el-tag>
              </div>
              <p class="text-xs text-slate-500">{{ m.model }} · {{ m.horsepower }}马力 · 累计 {{ m.workHours }} 小时</p>
              <p class="text-xs text-emerald-700">{{ m.reason }}</p>
            </div>
            <p v-if="recommend && recommend.machines.length === 0" class="text-xs text-slate-400">时间窗内无可用农机</p>
          </div>
        </div>
        <div>
          <h3 class="mb-2 text-sm font-bold">可用驾驶员</h3>
          <div class="max-h-56 space-y-2 overflow-auto pr-1">
            <div
              v-for="d in (recommend?.drivers || [])"
              :key="d.id"
              class="cursor-pointer rounded border p-2 text-sm"
              :class="selectedDriver === d.id ? 'border-emerald-500 bg-emerald-50' : 'border-slate-200 hover:border-emerald-300'"
              @click="selectedDriver = d.id"
            >
              <div class="flex items-center justify-between">
                <strong>{{ d.name }}</strong>
                <el-tag size="small" :type="STATUS_COLORS[d.status]">{{ d.status }}</el-tag>
              </div>
              <p class="text-xs text-slate-500">{{ d.shift }} · 休 {{ d.restDay }} · 评分 {{ d.rating }}</p>
              <p class="text-xs text-emerald-700">{{ d.reason }}</p>
            </div>
            <p v-if="recommend && recommend.drivers.length === 0" class="text-xs text-slate-400">时间窗内无可用驾驶员</p>
          </div>
        </div>
      </div>
    </div>
    <template #footer>
      <el-button @click="close">取消</el-button>
      <el-button type="primary" :loading="submitting" :disabled="!selectedMachine || !selectedDriver" @click="confirm">
        {{ mode === 'reassign' ? '确认改派' : '确认派单' }}
      </el-button>
    </template>
  </el-dialog>
</template>
