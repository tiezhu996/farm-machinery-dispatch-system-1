<script setup lang="ts">
import { reactive, ref, watch } from 'vue';
import type { FarmTask } from '../../types/domain';

const props = defineProps<{
  modelValue: boolean;
  editing: FarmTask | null;
}>();
const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void;
  (e: 'submit', payload: { taskType: string; fieldName: string; areaMu: number; estimatedHours: number; priority: string; plannedStartAt: string; plannedEndAt: string; notes: string; version?: number }): void;
}>();

interface Form {
  taskType: string;
  fieldName: string;
  areaMu: number | null;
  estimatedHours: number | null;
  priority: string;
  plannedStartAt: string;
  plannedEndAt: string;
  notes: string;
}

const TASK_TYPES = ['耕地', '播种', '施肥', '植保', '收割', '深松', '运输'];
const PRIORITIES = ['高', '中', '低'];
const submitting = ref(false);
const form = reactive<Form>(emptyForm());

function emptyForm(): Form {
  return {
    taskType: '耕地', fieldName: '', areaMu: null, estimatedHours: null,
    priority: '中', plannedStartAt: '', plannedEndAt: '', notes: '',
  };
}

function pad(n: number): string { return n < 10 ? '0' + n : '' + n; }
function toLocalInput(d: Date): string {
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}:00`;
}
function toIso(local: string): string { return local ? local.replace(' ', 'T') : ''; }
function fromIso(iso: string | null): string { return iso ? iso.replace('T', ' ').slice(0, 19) : ''; }

watch(() => props.modelValue, (v) => {
  if (v) {
    if (props.editing) {
      Object.assign(form, {
        taskType: props.editing.type, fieldName: props.editing.field,
        areaMu: props.editing.areaMu, estimatedHours: props.editing.estimatedHours,
        priority: props.editing.priority,
        plannedStartAt: fromIso(props.editing.plannedStartAt), plannedEndAt: fromIso(props.editing.plannedEndAt),
        notes: props.editing.notes || '',
      });
    } else {
      Object.assign(form, emptyForm());
      const start = new Date(); start.setTime(start.getTime() + 3600000); start.setMinutes(0, 0, 0);
      const end = new Date(start.getTime() + 4 * 3600000);
      form.plannedStartAt = toLocalInput(start);
      form.plannedEndAt = toLocalInput(end);
    }
    submitting.value = false;
  }
});

function close() { emit('update:modelValue', false); }

function submit() {
  if (!form.fieldName.trim()) return;
  if (!form.areaMu || form.areaMu <= 0) return;
  if (!form.estimatedHours || form.estimatedHours <= 0) return;
  if (!form.plannedStartAt || !form.plannedEndAt) return;
  if (new Date(toIso(form.plannedEndAt)).getTime() <= new Date(toIso(form.plannedStartAt)).getTime()) return;
  submitting.value = true;
  emit('submit', {
    taskType: form.taskType, fieldName: form.fieldName.trim(),
    areaMu: Number(form.areaMu), estimatedHours: Number(form.estimatedHours),
    priority: form.priority,
    plannedStartAt: toIso(form.plannedStartAt), plannedEndAt: toIso(form.plannedEndAt),
    notes: form.notes,
    version: props.editing?.version,
  });
}

defineExpose({ resetSubmitting: () => (submitting.value = false) });
</script>

<template>
  <el-dialog :model-value="modelValue" :title="editing ? '编辑任务' : '新建任务'" width="520px" @update:model-value="emit('update:modelValue', $event)">
    <el-form :model="form" label-width="90px">
      <el-form-item label="作业类型">
        <el-select v-model="form.taskType" class="w-full">
          <el-option v-for="t in TASK_TYPES" :key="t" :label="t" :value="t" />
        </el-select>
      </el-form-item>
      <el-form-item label="地块">
        <el-input v-model="form.fieldName" placeholder="例如 北岭 1 号田" />
      </el-form-item>
      <el-form-item label="面积(亩)">
        <el-input-number v-model="form.areaMu" :min="0.1" :step="1" :precision="2" class="w-full" />
      </el-form-item>
      <el-form-item label="预计工时(小时)">
        <el-input-number v-model="form.estimatedHours" :min="0.1" :step="0.5" :precision="2" class="w-full" />
      </el-form-item>
      <el-form-item label="优先级">
        <el-radio-group v-model="form.priority">
          <el-radio v-for="p in PRIORITIES" :key="p" :value="p">{{ p }}</el-radio>
        </el-radio-group>
      </el-form-item>
      <el-form-item label="开始时间">
        <el-input v-model="form.plannedStartAt" placeholder="YYYY-MM-DD HH:mm:ss" />
      </el-form-item>
      <el-form-item label="结束时间">
        <el-input v-model="form.plannedEndAt" placeholder="YYYY-MM-DD HH:mm:ss" />
      </el-form-item>
      <el-form-item label="备注">
        <el-input v-model="form.notes" type="textarea" :rows="2" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="close">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="submit">
        {{ editing ? '保存' : '创建' }}
      </el-button>
    </template>
  </el-dialog>
</template>
