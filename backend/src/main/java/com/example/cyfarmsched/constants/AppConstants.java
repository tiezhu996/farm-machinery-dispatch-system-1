package com.example.cyfarmsched.constants;

public final class AppConstants {
    public static final String SERVICE_NAME = "cyfarmsched";

    public static final String MACHINE_IDLE = "空闲";
    public static final String MACHINE_DISPATCHED = "已派单";
    public static final String MACHINE_WORKING = "作业中";
    public static final String MACHINE_REPAIR = "维修中";

    public static final String TASK_PENDING = "待派单";
    public static final String TASK_DISPATCHED = "已派单";
    public static final String TASK_WORKING = "作业中";
    public static final String TASK_COMPLETED = "已完成";
    public static final String TASK_CANCELLED = "已取消";

    public static final String DRIVER_IDLE = "可派单";
    public static final String DRIVER_DISPATCHED = "已派单";
    public static final String DRIVER_ON_DUTY = "在岗";
    public static final String DRIVER_WORKING = "作业中";
    public static final String DRIVER_REST = "休息";

    public static final int MAINTENANCE_WARNING_DAYS = 7;
    public static final int MAINTENANCE_WARNING_HOURS = 20;

    public static final String HISTORY_CREATE = "CREATE";
    public static final String HISTORY_EDIT = "EDIT";
    public static final String HISTORY_DISPATCH = "DISPATCH";
    public static final String HISTORY_REASSIGN = "REASSIGN";
    public static final String HISTORY_CANCEL = "CANCEL";
    public static final String HISTORY_START = "START";
    public static final String HISTORY_COMPLETE = "COMPLETE";

    private AppConstants() {
    }
}
