<script setup lang="ts">
import { STATUS_COLORS } from '../constants/app.constants';
import type { Driver } from '../types/domain';

defineProps<{ drivers: Driver[] }>();
const emit = defineEmits<{ (e: 'batch-reorder', driver: Driver): void }>();
</script>

<template>
  <section class="rounded-lg border border-slate-200 bg-white p-4 shadow-sm">
    <h2 class="mb-3 text-lg font-black">驾驶员管理</h2>
    <div class="grid gap-3 md:grid-cols-3">
      <article v-for="driver in drivers" :key="driver.id" class="rounded-md border border-slate-200 p-3">
        <div class="flex items-center justify-between">
          <strong>{{ driver.name }}</strong>
          <div class="flex items-center gap-2">
            <el-rate :model-value="driver.rating" disabled size="small" />
            <el-tag :type="STATUS_COLORS[driver.status] || 'info'" size="small">{{ driver.status }}</el-tag>
          </div>
        </div>
        <p class="mt-2 text-sm text-slate-600">{{ driver.licenseNo }}</p>
        <p class="text-sm text-slate-600">{{ driver.phone }}</p>
        <p class="mt-2 text-sm text-emerald-700">
          {{ driver.shift }} · 休 {{ driver.restDay }} · 月累计 {{ driver.monthAreaMu }} 亩
        </p>
        <div class="mt-2 flex justify-end">
          <el-button
            v-if="driver.status !== '休息'"
            type="warning"
            link
            size="small"
            @click="emit('batch-reorder', driver)"
          >请假重排</el-button>
          <span v-else class="text-xs text-slate-400">休息中</span>
        </div>
      </article>
    </div>
  </section>
</template>
