<script setup lang="ts">
import { reactive, ref, watch } from 'vue';
import type { FarmTask } from '../../types/domain';

const props = defineProps<{
  modelValue: boolean;
  task: FarmTask | null;
}>();
const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void;
  (e: 'submit', payload: { actualHours: number; actualAreaMu: number }): void;
}>();

const form = reactive({ actualHours: 0, actualAreaMu: 0 });
const submitting = ref(false);

watch(() => props.modelValue, (v) => {
  if (v && props.task) {
    form.actualHours = props.task.estimatedHours;
    form.actualAreaMu = props.task.areaMu;
    submitting.value = false;
  }
});

function close() { emit('update:modelValue', false); }
function submit() {
  if (!form.actualHours || form.actualHours <= 0) return;
  if (!form.actualAreaMu || form.actualAreaMu <= 0) return;
  submitting.value = true;
  emit('submit', { actualHours: form.actualHours, actualAreaMu: form.actualAreaMu });
}
defineExpose({ resetSubmitting: () => (submitting.value = false) });
</script>

<template>
  <el-dialog :model-value="modelValue" title="完工上报" width="420px" @update:model-value="emit('update:modelValue', $event)">
    <el-form label-width="110px">
      <el-form-item label="实际工时(小时)">
        <el-input-number v-model="form.actualHours" :min="0.1" :step="0.5" :precision="2" class="w-full" />
      </el-form-item>
      <el-form-item label="实际面积(亩)">
        <el-input-number v-model="form.actualAreaMu" :min="0.1" :step="1" :precision="2" class="w-full" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="close">取消</el-button>
      <el-button type="success" :loading="submitting" @click="submit">确认完工</el-button>
    </template>
  </el-dialog>
</template>
