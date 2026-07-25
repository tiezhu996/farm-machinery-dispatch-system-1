<script setup lang="ts">
import { reactive, ref, watch } from 'vue';
import { ElMessage } from 'element-plus';
import { createTask, updateTask } from '../services/dispatch.service';
import type { FarmTask } from '../types/domain';

const props = defineProps<{ modelValue: boolean; task: FarmTask | null }>();
const emit = defineEmits<{
  (e: 'update:modelValue', value: boolean): void;
  (e: 'saved'): void;
}>();

const saving = ref(false);
const form = reactive({
  type: '',
  field: '',
  areaMu: 0,
  estimatedHours: 0,
  priority: '中',
  windowStart: '',
  windowEnd: '',
});

// 打开时根据是否有 task 预填（编辑）或清空（新建）
watch(
  () => props.modelValue,
  (open) => {
    if (!open) {
      return;
    }
    if (props.task) {
      form.type = props.task.type;
      form.field = props.task.field;
      form.areaMu = props.task.areaMu;
      form.estimatedHours = props.task.estimatedHours;
      form.priority = props.task.priority;
      form.windowStart = props.task.windowStart;
      form.windowEnd = props.task.windowEnd;
    } else {
      form.type = '';
      form.field = '';
      form.areaMu = 0;
      form.estimatedHours = 0;
      form.priority = '中';
      form.windowStart = '';
      form.windowEnd = '';
    }
  },
);

const close = () => emit('update:modelValue', false);

const submit = async () => {
  if (!form.type || !form.field || !form.windowStart || !form.windowEnd) {
    ElMessage.warning('请填写作业类型、地块和时间窗');
    return;
  }
  if (form.areaMu <= 0 || form.estimatedHours <= 0) {
    ElMessage.warning('面积（亩）与预计工时（小时）必须大于 0');
    return;
  }
  saving.value = true;
  try {
    if (props.task) {
      await updateTask(props.task.id, { ...form });
      ElMessage.success('任务已更新');
    } else {
      await createTask({ ...form });
      ElMessage.success('任务已创建');
    }
    emit('saved');
    close();
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '保存失败');
  } finally {
    saving.value = false;
  }
};
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    :title="task ? '编辑任务' : '新建任务'"
    width="520px"
    @update:model-value="close"
  >
    <el-form label-width="96px">
      <el-form-item label="作业类型" required>
        <el-input v-model="form.type" placeholder="如 耕地 / 播种 / 收割" />
      </el-form-item>
      <el-form-item label="地块" required>
        <el-input v-model="form.field" placeholder="如 北岭 1 号田" />
      </el-form-item>
      <el-form-item label="面积(亩)" required>
        <el-input-number v-model="form.areaMu" :min="0" :step="1" class="w-full" />
      </el-form-item>
      <el-form-item label="工时(小时)" required>
        <el-input-number v-model="form.estimatedHours" :min="0" :step="0.5" class="w-full" />
      </el-form-item>
      <el-form-item label="优先级">
        <el-select v-model="form.priority" class="w-full">
          <el-option label="高" value="高" />
          <el-option label="中" value="中" />
          <el-option label="低" value="低" />
        </el-select>
      </el-form-item>
      <el-form-item label="时间窗起" required>
        <el-date-picker
          v-model="form.windowStart"
          type="datetime"
          value-format="YYYY-MM-DD HH:mm:ss"
          placeholder="开始时间"
          class="w-full"
        />
      </el-form-item>
      <el-form-item label="时间窗止" required>
        <el-date-picker
          v-model="form.windowEnd"
          type="datetime"
          value-format="YYYY-MM-DD HH:mm:ss"
          placeholder="结束时间"
          class="w-full"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="close">取消</el-button>
      <el-button type="primary" :loading="saving" @click="submit">保存</el-button>
    </template>
  </el-dialog>
</template>
