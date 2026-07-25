<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import { ElMessage } from 'element-plus';
import { STATUS_COLORS } from '../../constants/app.constants';
import { confirmBatchReorder, previewBatchReorder } from '../../services/storage.service';
import type { BatchReorderPayload, BatchReorderPreview } from '../../types/domain';

interface BatchTarget {
  resourceType: 'MACHINE' | 'DRIVER';
  resourceCode?: string | null;
  driverId?: number | null;
  label: string;
}

const props = defineProps<{
  modelValue: boolean;
  target: BatchTarget | null;
}>();
const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void;
  (e: 'confirmed'): void;
}>();

const reason = ref('');
const loading = ref(false);
const confirming = ref(false);
const preview = ref<BatchReorderPreview | null>(null);
const errorMsg = ref('');

watch(() => props.modelValue, (v) => {
  if (v) {
    reason.value = props.target?.resourceType === 'MACHINE' ? '农机故障' : '驾驶员请假';
    preview.value = null;
    errorMsg.value = '';
  }
});

function close() { emit('update:modelValue', false); }

async function loadPreview() {
  if (!props.target) return;
  loading.value = true;
  errorMsg.value = '';
  try {
    const payload: BatchReorderPayload = {
      resourceType: props.target.resourceType,
      resourceCode: props.target.resourceCode,
      driverId: props.target.driverId,
      reason: reason.value || undefined,
    };
    preview.value = await previewBatchReorder(payload);
  } catch (err) {
    errorMsg.value = err instanceof Error ? err.message : '预览失败';
    ElMessage.error(errorMsg.value);
  } finally {
    loading.value = false;
  }
}

async function doConfirm() {
  if (!props.target || !preview.value?.allResolvable) return;
  confirming.value = true;
  try {
    const payload: BatchReorderPayload = {
      resourceType: props.target.resourceType,
      resourceCode: props.target.resourceCode,
      driverId: props.target.driverId,
      reason: reason.value || undefined,
    };
    const result = await confirmBatchReorder(payload);
    ElMessage.success(`已原子改派 ${result.reassignedCount} 个任务`);
    emit('confirmed');
    close();
  } catch (err) {
    errorMsg.value = err instanceof Error ? err.message : '改派失败';
    ElMessage.error(errorMsg.value);
  } finally {
    confirming.value = false;
  }
}

const title = computed(() => {
  if (!props.target) return '突发中断批量重排';
  return props.target.resourceType === 'MACHINE'
    ? `农机故障重排 · ${props.target.label}`
    : `驾驶员请假重排 · ${props.target.label}`;
});

function fmtTime(s: string): string { return s ? s.replace('T', ' ').slice(0, 16) : ''; }
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    :title="title"
    width="780px"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <div class="space-y-4">
      <el-form label-position="top" size="small">
        <el-form-item label="中断原因">
          <el-input v-model="reason" placeholder="例如：农机皮带断裂 / 驾驶员病假" maxlength="100" />
        </el-form-item>
      </el-form>

      <div v-if="!preview" class="flex justify-center">
        <el-button type="primary" :loading="loading" @click="loadPreview">预览受影响任务</el-button>
      </div>

      <div v-loading="loading">
        <div v-if="preview" class="space-y-3">
          <div class="flex items-center gap-2 rounded-md bg-slate-50 p-3 text-sm">
            <el-tag type="info" size="small">{{ preview.resourceIdentifier }}</el-tag>
            <span>受影响任务 <strong>{{ preview.affectedCount }}</strong> 个</span>
            <el-tag v-if="preview.allResolvable" type="success" size="small">全部可安置</el-tag>
            <el-tag v-else type="danger" size="small">{{ preview.conflicts.length }} 个无法安置</el-tag>
          </div>

          <el-alert
            v-if="!preview.allResolvable"
            type="error"
            :closable="false"
            show-icon
            title="存在无法安置的任务，整批改派将回滚"
          >
            <template #default>
              <p class="text-xs">以下任务时间窗内无可用替代资源：</p>
              <ul class="ml-4 list-disc text-xs">
                <li v-for="c in preview.conflicts" :key="c">{{ c }}</li>
              </ul>
            </template>
          </el-alert>

          <el-table :data="preview.affectedTasks" size="small" max-height="300" border>
            <el-table-column prop="taskNo" label="任务号" width="110" />
            <el-table-column label="作业" width="120">
              <template #default="{ row }">{{ row.taskType }} · {{ row.field }}</template>
            </el-table-column>
            <el-table-column label="时间窗" width="200">
              <template #default="{ row }">{{ fmtTime(row.plannedStart) }} ~ {{ fmtTime(row.plannedEnd) }}</template>
            </el-table-column>
            <el-table-column label="当前资源" width="130">
              <template #default="{ row }">
                <div class="text-xs">{{ row.currentMachineCode || '—' }}</div>
                <div class="text-xs text-slate-500">{{ row.currentDriverName || '—' }}</div>
              </template>
            </el-table-column>
            <el-table-column label="建议替代" min-width="150">
              <template #default="{ row }">
                <div v-if="row.resolvable">
                  <div class="text-xs text-emerald-700">{{ row.suggestedMachineCode }}</div>
                  <div class="text-xs text-emerald-600">{{ row.suggestedDriverName }}</div>
                </div>
                <div v-else class="text-xs text-red-600">{{ row.unresolvableReason }}</div>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="80">
              <template #default="{ row }">
                <el-tag :type="STATUS_COLORS[row.status] || 'info'" size="small">{{ row.status }}</el-tag>
              </template>
            </el-table-column>
          </el-table>

          <details class="rounded border border-slate-200 p-2 text-xs">
            <summary class="cursor-pointer font-bold text-slate-600">可用替代资源（{{ preview.machineAlternatives.length }} 台农机 / {{ preview.driverAlternatives.length }} 名驾驶员）</summary>
            <div class="mt-2 grid gap-2 md:grid-cols-2">
              <div>
                <p class="font-bold text-slate-500">农机池</p>
                <ul class="ml-4 list-disc">
                  <li v-for="m in preview.machineAlternatives" :key="m.code">
                    {{ m.code }} {{ m.name }} · {{ m.model }} · <el-tag :type="STATUS_COLORS[m.status]" size="small">{{ m.status }}</el-tag>
                  </li>
                </ul>
              </div>
              <div>
                <p class="font-bold text-slate-500">驾驶员池</p>
                <ul class="ml-4 list-disc">
                  <li v-for="d in preview.driverAlternatives" :key="d.id">
                    {{ d.name }} · {{ d.shift }} · 休{{ d.restDay }} · <el-tag :type="STATUS_COLORS[d.status]" size="small">{{ d.status }}</el-tag>
                  </li>
                </ul>
              </div>
            </div>
          </details>
        </div>
      </div>
    </div>

    <template #footer>
      <el-button @click="close">关闭</el-button>
      <el-button
        v-if="preview && !preview.allResolvable"
        type="warning"
        :loading="loading"
        @click="loadPreview"
      >重新预览</el-button>
      <el-button
        v-if="preview && preview.allResolvable"
        type="primary"
        :loading="confirming"
        @click="doConfirm"
      >确认原子改派（{{ preview.affectedCount }} 个任务）</el-button>
    </template>
  </el-dialog>
</template>
