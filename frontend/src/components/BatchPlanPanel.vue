<script setup lang="ts">
import { computed, ref } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import { STATUS_COLORS } from '../constants/app.constants';
import {
  adjustPlanItem,
  cancelPlan,
  commitPlan,
  createPlan,
  getPlan,
  listPlans,
  newCommitKey,
  previewPlan,
} from '../services/dispatch.service';
import type { DispatchPlan, Driver, Machine, PlanItem } from '../types/domain';

const props = defineProps<{ machines: Machine[]; drivers: Driver[] }>();
const emit = defineEmits<{ (e: 'changed'): void }>();

const plans = ref<DispatchPlan[]>([]);
const activePlan = ref<DispatchPlan | null>(null);
const filterDate = ref('');
const filterField = ref('');
const title = ref('');
const busy = ref(false);
const loadingList = ref(false);

/** 方案状态标签配色（复用现有 STATUS_COLORS 语义）。 */
const planTagType = (status: string): string => {
  const map: Record<string, string> = {
    草稿: 'info',
    已提交: 'success',
    已失败: 'danger',
    已撤销: 'info',
  };
  return map[status] ?? 'info';
};

const hasConflict = computed(
  () => !!activePlan.value?.items.some((it) => it.previewStatus !== 'ok'),
);

const loadPlans = async () => {
  loadingList.value = true;
  try {
    plans.value = await listPlans();
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '获取方案列表失败');
  } finally {
    loadingList.value = false;
  }
};

const openPlan = async (planId: string) => {
  try {
    activePlan.value = await getPlan(planId);
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '获取方案详情失败');
  }
};

const handleCreate = async () => {
  const payload: { title?: string; filterDate?: string; filterField?: string } = {};
  if (title.value) {
    payload.title = title.value;
  }
  if (filterDate.value) {
    payload.filterDate = filterDate.value;
  }
  if (filterField.value) {
    payload.filterField = filterField.value;
  }
  busy.value = true;
  try {
    const plan = await createPlan(payload);
    activePlan.value = plan;
    ElMessage.success(`草稿方案已生成，含 ${plan.items.length} 个任务`);
    await loadPlans();
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '创建方案失败');
  } finally {
    busy.value = false;
  }
};

const handlePreview = async () => {
  if (!activePlan.value) {
    return;
  }
  busy.value = true;
  try {
    activePlan.value = await previewPlan(activePlan.value.id);
    ElMessage.success('已重新预演');
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '预演失败');
  } finally {
    busy.value = false;
  }
};

const handleAdjust = async (item: PlanItem) => {
  if (!activePlan.value) {
    return;
  }
  busy.value = true;
  try {
    activePlan.value = await adjustPlanItem(
      activePlan.value.id,
      item.taskId,
      item.machineCode,
      item.driverName,
    );
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : '调整失败');
  } finally {
    busy.value = false;
  }
};

const handleCommit = async () => {
  if (!activePlan.value) {
    return;
  }
  const plan = activePlan.value;
  busy.value = true;
  try {
    // 携带 version 做并发陈旧校验、commitKey 做作用域幂等
    activePlan.value = await commitPlan(plan.id, plan.version, newCommitKey());
    ElMessage.success('方案已原子提交，全部任务已派单');
    await loadPlans();
    emit('changed');
  } catch (err) {
    // 冲突/过期/陈旧 -> 整批失败，刷新方案查看失败明细
    ElMessage.error(err instanceof Error ? err.message : '提交失败');
    await openPlan(plan.id);
    await loadPlans();
    emit('changed');
  } finally {
    busy.value = false;
  }
};

const handleCancel = async () => {
  if (!activePlan.value) {
    return;
  }
  const plan = activePlan.value;
  try {
    const { value } = await ElMessageBox.prompt('请输入撤销原因', '撤销方案', {
      confirmButtonText: '确认撤销',
      cancelButtonText: '返回',
      inputValue: '计划调整',
    });
    busy.value = true;
    activePlan.value = await cancelPlan(plan.id, plan.version, value || '计划调整');
    ElMessage.success('方案已撤销，未开工任务已回退');
    await loadPlans();
    emit('changed');
  } catch (err) {
    if (err instanceof Error) {
      ElMessage.error(err.message);
    }
  } finally {
    busy.value = false;
  }
};
</script>

<template>
  <section class="rounded-lg border border-slate-200 bg-white p-4 shadow-sm">
    <div class="mb-3 flex items-center justify-between">
      <h2 class="text-lg font-black">批量调度方案</h2>
      <el-button size="small" :loading="loadingList" @click="loadPlans">刷新方案</el-button>
    </div>

    <!-- 过滤 + 创建 -->
    <div class="mb-4 flex flex-wrap items-end gap-2">
      <el-input v-model="title" placeholder="方案名称（可选）" size="small" class="w-44" />
      <el-date-picker
        v-model="filterDate"
        type="date"
        value-format="YYYY-MM-DD"
        placeholder="按日期"
        size="small"
        class="w-40"
      />
      <el-input v-model="filterField" placeholder="按地块（可选）" size="small" class="w-40" />
      <el-button size="small" type="primary" :loading="busy" @click="handleCreate">
        生成草稿方案
      </el-button>
      <span class="text-xs text-slate-400">按日期/地块选取待派单任务，自动预演推荐、冲突与工时</span>
    </div>

    <!-- 已有方案列表 -->
    <div v-if="plans.length" class="mb-4 flex flex-wrap gap-2">
      <el-tag
        v-for="p in plans"
        :key="p.id"
        :type="planTagType(p.status)"
        class="cursor-pointer"
        @click="openPlan(p.id)"
      >
        #{{ p.id }} {{ p.title }} · {{ p.status }}
      </el-tag>
    </div>

    <!-- 方案详情 / 预演表 -->
    <template v-if="activePlan">
      <div class="mb-2 flex items-center gap-2">
        <strong>{{ activePlan.title }}</strong>
        <el-tag :type="planTagType(activePlan.status)" size="small">{{ activePlan.status }}</el-tag>
        <span class="text-xs text-slate-500">版本 v{{ activePlan.version }}</span>
        <span v-if="activePlan.expiresAt" class="text-xs text-slate-400">
          有效期至 {{ activePlan.expiresAt }}
        </span>
      </div>

      <el-alert
        v-if="activePlan.failDetail"
        :title="`失败明细：${activePlan.failDetail}`"
        type="error"
        :closable="false"
        show-icon
        class="mb-2"
      />

      <el-table :data="activePlan.items" size="small" border>
        <el-table-column label="任务" min-width="140">
          <template #default="{ row }">
            <div>{{ row.taskType }} · {{ row.field }}</div>
            <div class="text-xs text-slate-400">#{{ row.taskId }} · {{ row.windowStart }} ~ {{ row.windowEnd }}</div>
          </template>
        </el-table-column>
        <el-table-column label="农机" width="180">
          <template #default="{ row }">
            <el-select
              v-model="row.machineCode"
              size="small"
              placeholder="选农机"
              :disabled="activePlan.status !== '草稿'"
              @change="handleAdjust(row)"
            >
              <el-option
                v-for="m in props.machines"
                :key="m.code"
                :label="`${m.code} · ${m.name}`"
                :value="m.code"
              />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="驾驶员" width="160">
          <template #default="{ row }">
            <el-select
              v-model="row.driverName"
              size="small"
              placeholder="选驾驶员"
              :disabled="activePlan.status !== '草稿'"
              @change="handleAdjust(row)"
            >
              <el-option
                v-for="d in props.drivers"
                :key="d.id"
                :label="`${d.name} · ${d.shift}`"
                :value="d.name"
              />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="工时(小时)" width="96">
          <template #default="{ row }">{{ row.estimatedHours }}</template>
        </el-table-column>
        <el-table-column label="预演" min-width="140">
          <template #default="{ row }">
            <el-tag v-if="row.previewStatus === 'ok'" type="success" size="small">可派</el-tag>
            <el-tooltip v-else :content="row.conflictReason || '冲突'" placement="top">
              <el-tag type="danger" size="small">冲突</el-tag>
            </el-tooltip>
          </template>
        </el-table-column>
      </el-table>

      <div class="mt-3 flex flex-wrap items-center gap-2">
        <template v-if="activePlan.status === '草稿'">
          <el-button size="small" :loading="busy" @click="handlePreview">重新预演</el-button>
          <el-button
            size="small"
            type="primary"
            :loading="busy"
            :disabled="hasConflict"
            @click="handleCommit"
          >
            原子提交
          </el-button>
          <span v-if="hasConflict" class="text-xs text-red-500">存在冲突，提交将整批失败</span>
        </template>
        <el-button
          v-if="activePlan.status === '草稿' || activePlan.status === '已提交'"
          size="small"
          type="danger"
          plain
          :loading="busy"
          @click="handleCancel"
        >
          撤销方案
        </el-button>
      </div>
    </template>

    <el-empty v-else description="尚未选择方案，请生成草稿或点选上方方案" :image-size="72" />
  </section>
</template>
