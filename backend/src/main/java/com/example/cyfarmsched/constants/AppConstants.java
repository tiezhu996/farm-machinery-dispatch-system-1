package com.example.cyfarmsched.constants;

public final class AppConstants {
    public static final String SERVICE_NAME = "cyfarmsched";

    // 农机状态
    public static final String MACHINE_IDLE = "空闲";
    public static final String MACHINE_WORKING = "作业中";
    public static final String MACHINE_REPAIR = "维修中";
    // 兼容旧引用
    public static final String STATUS_IDLE = MACHINE_IDLE;
    public static final String STATUS_WORKING = MACHINE_WORKING;
    public static final String STATUS_REPAIR = MACHINE_REPAIR;

    // 统一任务状态：待派单 / 已派单 / 作业中 / 已完成 / 已取消
    public static final String TASK_PENDING = "待派单";
    public static final String TASK_DISPATCHED = "已派单";
    public static final String TASK_WORKING = "作业中";
    public static final String TASK_DONE = "已完成";
    public static final String TASK_CANCELLED = "已取消";

    // 驾驶员状态
    public static final String DRIVER_ON_DUTY = "在岗";
    public static final String DRIVER_AVAILABLE = "可派单";
    public static final String DRIVER_RESTING = "休息";

    // 批量调度方案状态（生命周期独立于任务五态）
    public static final String PLAN_DRAFT = "草稿";
    public static final String PLAN_COMMITTED = "已提交";
    public static final String PLAN_FAILED = "已失败";
    public static final String PLAN_CANCELLED = "已撤销";

    public static final int MAINTENANCE_WARNING_DAYS = 7;

    private AppConstants() {
    }
}
