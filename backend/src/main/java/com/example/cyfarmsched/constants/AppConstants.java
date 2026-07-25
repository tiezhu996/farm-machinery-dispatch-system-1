package com.example.cyfarmsched.constants;

public final class AppConstants {
    public static final String SERVICE_NAME = "cyfarmsched";

    public static final String STATUS_IDLE = "空闲";
    public static final String STATUS_WORKING = "作业中";
    public static final String STATUS_REPAIR = "维修中";

    public static final String TASK_PENDING = "待派单";
    public static final String TASK_DISPATCHED = "已派单";
    public static final String TASK_IN_PROGRESS = "作业中";
    public static final String TASK_COMPLETED = "已完成";
    public static final String TASK_CANCELLED = "已取消";

    public static final String ACTION_CREATE = "新建";
    public static final String ACTION_UPDATE = "编辑";
    public static final String ACTION_DISPATCH = "派单";
    public static final String ACTION_REASSIGN = "改派";
    public static final String ACTION_START = "开工";
    public static final String ACTION_COMPLETE = "完工";
    public static final String ACTION_CANCEL = "取消";

    public static final int MAINTENANCE_WARNING_DAYS = 7;

    private AppConstants() {
    }
}
