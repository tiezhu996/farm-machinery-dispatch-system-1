package com.example.cyfarmsched.model;

import java.util.List;

/** 批量调度方案（生命周期：草稿/已提交/已失败/已撤销，独立于任务五态）。 */
public record DispatchPlan(
        String id,
        String title,
        String filterDate,
        String filterField,
        String status,
        int version,
        String expiresAt,
        String failDetail,
        String createdAt,
        String updatedAt,
        List<PlanItem> items) {
}
