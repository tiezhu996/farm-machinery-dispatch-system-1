package com.example.cyfarmsched.service;

import com.example.cyfarmsched.constants.AppConstants;
import com.example.cyfarmsched.exceptions.BusinessException;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Set;

/**
 * 调度纯规则：任务状态机流转判定 + 资源时间窗重叠判定。
 * 无副作用、不依赖 Spring，便于单元测试覆盖状态流转与冲突边界。
 */
public final class DispatchRules {

    /** 允许的状态流转：from -> 允许到达的 to 集合。 */
    private static final Map<String, Set<String>> TRANSITIONS = Map.of(
            AppConstants.TASK_PENDING, Set.of(AppConstants.TASK_DISPATCHED, AppConstants.TASK_CANCELLED),
            AppConstants.TASK_DISPATCHED, Set.of(AppConstants.TASK_DISPATCHED, AppConstants.TASK_WORKING, AppConstants.TASK_CANCELLED),
            AppConstants.TASK_WORKING, Set.of(AppConstants.TASK_DONE, AppConstants.TASK_CANCELLED),
            AppConstants.TASK_DONE, Set.of(),
            AppConstants.TASK_CANCELLED, Set.of());

    private static final Set<String> VALID_STATUSES = Set.of(
            AppConstants.TASK_PENDING, AppConstants.TASK_DISPATCHED,
            AppConstants.TASK_WORKING, AppConstants.TASK_DONE, AppConstants.TASK_CANCELLED);

    /** 允许改派（在原地调换资源）的状态：已派单、作业中。改派不改变任务状态。 */
    private static final Set<String> REASSIGNABLE = Set.of(
            AppConstants.TASK_DISPATCHED, AppConstants.TASK_WORKING);

    /** 资源被视为“有效占用”的任务状态：已派单、作业中。 */
    private static final Set<String> ACTIVE_STATUSES = Set.of(
            AppConstants.TASK_DISPATCHED, AppConstants.TASK_WORKING);

    private DispatchRules() {
    }

    public static boolean isValidStatus(String status) {
        return VALID_STATUSES.contains(status);
    }

    public static boolean isReassignable(String status) {
        return REASSIGNABLE.contains(status);
    }

    public static boolean isActive(String status) {
        return ACTIVE_STATUSES.contains(status);
    }

    /** 判断 from -> to 是否为合法流转（含 DISPATCHED->DISPATCHED 的改派场景）。 */
    public static boolean canTransition(String from, String to) {
        Set<String> allowed = TRANSITIONS.get(from);
        return allowed != null && allowed.contains(to);
    }

    /** 校验状态流转，非法时抛出带错误码的业务异常。 */
    public static void assertTransition(String from, String to) {
        if (!isValidStatus(from) || !isValidStatus(to)) {
            throw new BusinessException("INVALID_STATUS", "非法的任务状态：" + from + " -> " + to);
        }
        if (!canTransition(from, to)) {
            throw new BusinessException("ILLEGAL_TRANSITION",
                    "任务状态不允许从「" + from + "」流转到「" + to + "」");
        }
    }

    /**
     * 两个时间窗是否重叠。采用半开区间 [start, end)：首尾相接（前一个 end == 后一个 start）不算冲突。
     */
    public static boolean overlaps(LocalDateTime aStart, LocalDateTime aEnd,
                                   LocalDateTime bStart, LocalDateTime bEnd) {
        return aStart.isBefore(bEnd) && bStart.isBefore(aEnd);
    }

    /** 校验时间窗本身合法：起止非空且 start < end。 */
    public static void assertWindow(LocalDateTime start, LocalDateTime end) {
        if (start == null || end == null) {
            throw new BusinessException("INVALID_WINDOW", "时间窗起止时间不能为空");
        }
        if (!start.isBefore(end)) {
            throw new BusinessException("INVALID_WINDOW", "时间窗结束时间必须晚于开始时间");
        }
    }

    /** 面积与工时口径校验：面积（亩）、工时（小时）均须为正。 */
    public static void assertQuantities(double areaMu, double estimatedHours) {
        if (areaMu <= 0) {
            throw new BusinessException("INVALID_AREA", "作业面积（亩）必须大于 0");
        }
        if (estimatedHours <= 0) {
            throw new BusinessException("INVALID_HOURS", "预计工时（小时）必须大于 0");
        }
    }
}
