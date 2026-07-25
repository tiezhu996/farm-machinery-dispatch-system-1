<script setup lang="ts">
import { onMounted, ref } from 'vue';
import { ElMessage } from 'element-plus';
import DriverRoster from '../components/DriverRoster.vue';
import MachineTable from '../components/MachineTable.vue';
import MaintenanceList from '../components/MaintenanceList.vue';
import MapTrackPanel from '../components/MapTrackPanel.vue';
import MetricCard from '../components/MetricCard.vue';
import RecordStats from '../components/RecordStats.vue';
import TaskBoard from '../components/TaskBoard.vue';
import BatchReorderDialog from '../components/task/BatchReorderDialog.vue';
import { AppException } from '../errors/AppException';
import { logger } from '../logger/logger';
import { fetchFarmOverview } from '../services/storage.service';
import type { Driver, FarmOverview, Machine } from '../types/domain';

const overview = ref<FarmOverview>();
const loading = ref(true);
const error = ref('');
const refreshing = ref(false);

const reorderVisible = ref(false);
const reorderTarget = ref<{ resourceType: 'MACHINE' | 'DRIVER'; resourceCode?: string | null; driverId?: number | null; label: string } | null>(null);

async function load(showToast = false) {
  try {
    overview.value = await fetchFarmOverview();
    error.value = '';
    if (showToast) ElMessage.success('调度数据已刷新');
    logger.info('farm overview loaded');
  } catch (err) {
    error.value = err instanceof AppException ? err.message : err instanceof Error ? err.message : '加载失败';
    if (showToast) ElMessage.error(error.value);
  } finally {
    loading.value = false;
    refreshing.value = false;
  }
}

function refresh() {
  refreshing.value = true;
  void load(true);
}

function openMachineReorder(machine: Machine) {
  reorderTarget.value = { resourceType: 'MACHINE', resourceCode: machine.code, label: `${machine.code} ${machine.name}` };
  reorderVisible.value = true;
}

function openDriverReorder(driver: Driver) {
  reorderTarget.value = { resourceType: 'DRIVER', driverId: Number(driver.id), label: driver.name };
  reorderVisible.value = true;
}

onMounted(() => load(false));
</script>

<template>
  <div class="mx-auto max-w-7xl space-y-5 px-6 py-6">
    <el-alert v-if="error" :title="error" type="error" show-icon :closable="false" />
    <el-skeleton v-if="loading" :rows="8" animated />

    <template v-if="overview">
      <section class="grid gap-4 md:grid-cols-4">
        <MetricCard label="今日待办" :value="String(overview.board.todayTodos)" note="待派单+今日作业中" />
        <MetricCard label="空闲农机" :value="String(overview.board.idleMachines)" note="可直接派单" />
        <MetricCard label="累计作业面积" :value="`${overview.stats.totalAreaMu}亩`" note="日报/月报统计" />
        <MetricCard label="油耗成本" :value="`¥${overview.stats.fuelCost}`" note="按作业记录汇总" />
      </section>

      <section class="flex items-center justify-end">
        <el-button size="small" :loading="refreshing" @click="refresh">刷新看板</el-button>
      </section>

      <section class="grid gap-4 lg:grid-cols-[1.15fr_0.85fr]">
        <TaskBoard :tasks="overview.tasks" @changed="refresh" />
        <MapTrackPanel :tracks="overview.tracks" />
      </section>

      <MachineTable :machines="overview.machines" @batch-reorder="openMachineReorder" />

      <section class="grid gap-4 lg:grid-cols-[1fr_0.9fr]">
        <RecordStats :records="overview.records" />
        <MaintenanceList :reminders="overview.maintenance" />
      </section>

      <DriverRoster :drivers="overview.drivers" @batch-reorder="openDriverReorder" />

      <section class="rounded-lg border border-slate-200 bg-white p-4 shadow-sm">
        <h2 class="mb-3 text-lg font-black">近 7 日作业量趋势</h2>
        <div class="grid grid-cols-7 items-end gap-2">
          <div v-for="(value, index) in overview.board.sevenDayAreas" :key="index" class="text-center">
            <div class="rounded-t bg-emerald-600" :style="{ height: `${Math.max(8, value / 2)}px` }" />
            <p class="mt-2 text-xs text-slate-500">{{ overview.board.trendLabels[index] }}</p>
          </div>
        </div>
      </section>
    </template>

    <BatchReorderDialog
      v-model="reorderVisible"
      :target="reorderTarget"
      @confirmed="refresh"
    />
  </div>
</template>
