package com.example.cyfarmsched.service;

import com.example.cyfarmsched.constants.AppConstants;
import com.example.cyfarmsched.exceptions.BusinessException;
import com.example.cyfarmsched.model.DispatchPlan;
import com.example.cyfarmsched.model.FarmTask;
import com.example.cyfarmsched.model.PlanItem;
import com.example.cyfarmsched.repository.DashboardRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 批量调度方案服务。
 *
 * <p>能力：按日期/地块选多任务生成草稿方案 → 预演（推荐/冲突/工时）→ 人工调整 → 原子提交；
 * 方案过期或任一条目冲突则整批失败并落明细；可撤销未开工方案；逐任务写历史、资源状态与看板一致。
 * 方案生命周期（草稿/已提交/已失败/已撤销）独立于任务五态；草稿与失败明细可恢复。
 * 提交支持作用域幂等（commit_key）与并发陈旧校验（version 乐观锁）。</p>
 *
 * <p>事务边界由本服务自行用 {@link TransactionTemplate} 控制（而非仅依赖 Spring 代理的
 * {@code @Transactional}），原因是“整批失败必须可恢复”：冲突/过期时主事务需回滚（释放方案行锁、
 * 撤销任何半提交），随后在<strong>独立事务</strong>里持久化“已失败”状态与明细——若与主事务同事务，
 * 抛异常回滚会连同失败标记一起丢弃，导致方案停留在“草稿”。</p>
 */
@Service
public class PlanService {

    private static final DateTimeFormatter[] PARSERS = {
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
    };
    /** 方案默认有效期（分钟）：超过则视为过期，提交必整批失败。 */
    private static final long DEFAULT_TTL_MINUTES = 30;

    private final DashboardRepository repo;
    private final DispatchService dispatchService;
    /** 可空：生产由 Spring 注入真实事务管理器；纯内存单测传 null 时直接执行（Fake 仓储无需回滚）。 */
    private final TransactionTemplate txTemplate;

    /** Spring 使用的构造器：注入事务管理器以获得真实事务边界。 */
    @Autowired
    public PlanService(DashboardRepository repo, DispatchService dispatchService,
                       PlatformTransactionManager txManager) {
        this(repo, dispatchService, newReadCommittedTemplate(txManager));
    }

    /** 单元测试用（内存 Fake 仓储，无需真实事务）。 */
    public PlanService(DashboardRepository repo, DispatchService dispatchService) {
        this(repo, dispatchService, (TransactionTemplate) null);
    }

    private PlanService(DashboardRepository repo, DispatchService dispatchService, TransactionTemplate txTemplate) {
        this.repo = repo;
        this.dispatchService = dispatchService;
        this.txTemplate = txTemplate;
    }

    private static TransactionTemplate newReadCommittedTemplate(PlatformTransactionManager txManager) {
        TransactionTemplate t = new TransactionTemplate(txManager);
        // 与调度事务一致：READ COMMITTED，避免间隙锁导致并发死锁
        t.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        return t;
    }

    // -------------------- 创建草稿（按日期/地块选多任务） --------------------
    public DispatchPlan createDraft(Map<String, Object> body) {
        return runInTx(() -> {
            String title = optText(body, "title", "批量调度方案");
            String date = optText(body, "filterDate", null);
            String field = optText(body, "filterField", null);
            @SuppressWarnings("unchecked")
            List<Object> taskIds = body.get("taskIds") instanceof List ? (List<Object>) body.get("taskIds") : null;

            List<FarmTask> candidates;
            if (taskIds != null && !taskIds.isEmpty()) {
                candidates = new ArrayList<>();
                for (Object tid : taskIds) {
                    FarmTask t = repo.findTask(Long.parseLong(tid.toString()));
                    if (t != null && AppConstants.TASK_PENDING.equals(t.status())) {
                        candidates.add(t);
                    }
                }
            } else {
                candidates = repo.pendingTasksByFilter(date, field);
            }
            if (candidates.isEmpty()) {
                throw new BusinessException("EMPTY_PLAN", "没有符合条件的待派单任务");
            }

            LocalDateTime expiresAt = LocalDateTime.now().plusMinutes(DEFAULT_TTL_MINUTES);
            long planId = repo.insertPlan(title, date, field, expiresAt);
            for (FarmTask t : candidates) {
                repo.insertPlanItem(planId, Long.parseLong(t.id()), null, null, t.estimatedHours());
            }
            // 生成初始推荐并预演
            previewInternal(planId);
            return getPlan(planId);
        });
    }

    // -------------------- 预演（推荐 + 冲突 + 工时） --------------------
    public DispatchPlan preview(long planId) {
        return runInTx(() -> {
            mustDraft(planId);
            previewInternal(planId);
            return getPlan(planId);
        });
    }

    /**
     * 为每个条目：若未指派则给出时间窗推荐的首选资源；再对最终（人工或推荐）指派做冲突预演。
     * 冲突判定同时考虑库中既有占用与方案内部其它条目的相互占用。
     */
    private void previewInternal(long planId) {
        List<PlanItem> items = repo.planItems(planId);
        // 方案内部占用累加：resource -> 时间窗列表，用于检测同一方案内互相冲突
        List<String[]> machineWindows = new ArrayList<>(); // [code, start, end]
        List<String[]> driverWindows = new ArrayList<>();

        for (PlanItem item : items) {
            FarmTask task = repo.findTask(Long.parseLong(item.taskId()));
            LocalDateTime start = parseTime(task.windowStart());
            LocalDateTime end = parseTime(task.windowEnd());
            String machine = item.machineCode();
            String driver = item.driverName();

            // 未指派则推荐一个时间窗内不冲突的资源（库存 + 方案内）
            if (machine == null || machine.isBlank()) {
                machine = recommendMachine(task, machineWindows);
            }
            if (driver == null || driver.isBlank()) {
                driver = recommendDriver(task, driverWindows);
            }
            repo.updatePlanItemAssignment(planId, Long.parseLong(item.taskId()), machine, driver);

            String reason = evaluateConflict(task, machine, driver, start, end, machineWindows, driverWindows);
            if (reason == null) {
                repo.updatePlanItemPreview(Long.parseLong(item.id()), "ok", "");
                if (machine != null) {
                    machineWindows.add(new String[]{machine, task.windowStart(), task.windowEnd()});
                }
                if (driver != null) {
                    driverWindows.add(new String[]{driver, task.windowStart(), task.windowEnd()});
                }
            } else {
                repo.updatePlanItemPreview(Long.parseLong(item.id()), "conflict", reason);
            }
        }
    }

    private String recommendMachine(FarmTask task, List<String[]> planWindows) {
        LocalDateTime start = parseTime(task.windowStart());
        LocalDateTime end = parseTime(task.windowEnd());
        return repo.machines().stream()
                .filter(m -> !AppConstants.MACHINE_REPAIR.equals(m.status()))
                .filter(m -> repo.countMachineConflicts(m.code(), start, end, Long.parseLong(task.id())) == 0)
                .filter(m -> planWindows.stream().noneMatch(w -> w[0].equals(m.code())
                        && DispatchRules.overlaps(start, end, parseTime(w[1]), parseTime(w[2]))))
                .map(m -> m.code())
                .findFirst().orElse(null);
    }

    private String recommendDriver(FarmTask task, List<String[]> planWindows) {
        LocalDateTime start = parseTime(task.windowStart());
        LocalDateTime end = parseTime(task.windowEnd());
        return repo.drivers().stream()
                .filter(d -> !AppConstants.DRIVER_RESTING.equals(d.status()))
                .filter(d -> repo.countDriverConflicts(d.name(), start, end, Long.parseLong(task.id())) == 0)
                .filter(d -> planWindows.stream().noneMatch(w -> w[0].equals(d.name())
                        && DispatchRules.overlaps(start, end, parseTime(w[1]), parseTime(w[2]))))
                .map(d -> d.name())
                .findFirst().orElse(null);
    }

    private String evaluateConflict(FarmTask task, String machine, String driver,
                                    LocalDateTime start, LocalDateTime end,
                                    List<String[]> machineWindows, List<String[]> driverWindows) {
        if (machine == null) {
            return "无可用农机（时间窗内均冲突或维修中）";
        }
        if (driver == null) {
            return "无可用驾驶员（时间窗内均冲突或休息）";
        }
        var m = repo.findMachineByCode(machine);
        if (m == null) {
            return "农机不存在：" + machine;
        }
        if (AppConstants.MACHINE_REPAIR.equals(m.status())) {
            return "农机维修中：" + machine;
        }
        var d = repo.findDriverByName(driver);
        if (d == null) {
            return "驾驶员不存在：" + driver;
        }
        if (AppConstants.DRIVER_RESTING.equals(d.status())) {
            return "驾驶员休息中：" + driver;
        }
        long taskId = Long.parseLong(task.id());
        if (repo.countMachineConflicts(machine, start, end, taskId) > 0) {
            return "农机 " + machine + " 在该时间窗已被占用";
        }
        if (repo.countDriverConflicts(driver, start, end, taskId) > 0) {
            return "驾驶员 " + driver + " 在该时间窗已被占用";
        }
        // 方案内部互相冲突
        if (machineWindows.stream().anyMatch(w -> w[0].equals(machine)
                && DispatchRules.overlaps(start, end, parseTime(w[1]), parseTime(w[2])))) {
            return "农机 " + machine + " 与本方案内其它任务时间窗冲突";
        }
        if (driverWindows.stream().anyMatch(w -> w[0].equals(driver)
                && DispatchRules.overlaps(start, end, parseTime(w[1]), parseTime(w[2])))) {
            return "驾驶员 " + driver + " 与本方案内其它任务时间窗冲突";
        }
        return null;
    }

    // -------------------- 人工调整某条目的指派 --------------------
    public DispatchPlan adjustItem(long planId, long taskId, Map<String, Object> body) {
        return runInTx(() -> {
            mustDraft(planId);
            String machine = optText(body, "machineCode", null);
            String driver = optText(body, "driverName", null);
            repo.updatePlanItemAssignment(planId, taskId, machine, driver);
            previewInternal(planId); // 调整后重新预演，刷新冲突/推荐
            return getPlan(planId);
        });
    }

    // -------------------- 原子提交 --------------------
    public DispatchPlan commit(long planId, Map<String, Object> body) {
        String commitKey = optText(body, "commitKey", null);
        Integer expectedVersion = body.get("version") == null ? null : Integer.parseInt(body.get("version").toString());

        // 作用域幂等：同 commit_key 已提交过则直接返回该方案（重放安全，不重复派单）
        if (commitKey != null) {
            DispatchPlan byKey = repo.findPlanByCommitKey(commitKey);
            if (byKey != null) {
                return getPlan(Long.parseLong(byKey.id()));
            }
        }

        try {
            return runInTx(() -> commitInTx(planId, commitKey, expectedVersion));
        } catch (PlanFailedSignal f) {
            // 主事务已回滚（半提交撤销、方案行锁释放）；在独立事务里持久化“已失败”明细，保证可恢复
            runInTx(() -> {
                repo.updatePlanStatusWithVersion(planId, AppConstants.PLAN_FAILED, f.version, f.detail, null);
                return null;
            });
            throw new BusinessException(f.code, f.getMessage());
        }
    }

    /** 提交核心逻辑，运行于单一事务：任一异常都整体回滚，杜绝半提交。 */
    private DispatchPlan commitInTx(long planId, String commitKey, Integer expectedVersion) {
        DispatchPlan plan = lockDraft(planId);

        // 并发陈旧校验：调用方持有的 version 必须与当前一致（陈旧不算“方案失败”，仅拒绝提交）
        if (expectedVersion != null && expectedVersion != plan.version()) {
            throw new BusinessException("PLAN_STALE", "方案已被其它操作修改（版本陈旧），请刷新后重试");
        }

        // 过期校验：过期则整批失败
        if (plan.expiresAt() != null && parseTime(plan.expiresAt()).isBefore(LocalDateTime.now())) {
            throw new PlanFailedSignal("PLAN_EXPIRED", "方案已过期，已整批失败", "方案已过期，提交被拒绝", plan.version());
        }

        // 重新预演一次，确保提交前冲突判定基于最新库存状态
        previewInternal(planId);
        List<PlanItem> items = repo.planItems(planId);
        if (items.isEmpty()) {
            throw new BusinessException("EMPTY_PLAN", "方案没有任何条目");
        }
        List<String> conflicts = items.stream()
                .filter(it -> !"ok".equals(it.previewStatus()))
                .map(it -> "任务" + it.taskId() + "：" + it.conflictReason())
                .toList();
        if (!conflicts.isEmpty()) {
            String detail = String.join("；", conflicts);
            throw new PlanFailedSignal("PLAN_CONFLICT", "存在冲突，整批失败：" + detail, detail, plan.version());
        }

        // 逐条派单：同一事务内原子执行，任一异常将整体回滚（无半提交）。
        // 若提交期发生资源竞争（预演后被抢占），转为整批失败并落明细。
        try {
            for (PlanItem it : items) {
                long taskId = Long.parseLong(it.taskId());
                // 作用域幂等键绑定到方案+任务，保证批量重试对每个任务只落一次
                String itemKey = commitKey == null ? null : commitKey + ":" + taskId;
                dispatchService.doDispatch(taskId, it.machineCode(), it.driverName(), itemKey);
            }
        } catch (BusinessException e) {
            throw new PlanFailedSignal(e.getCode(), "提交时发生冲突，整批失败：" + e.getMessage(),
                    e.getMessage(), plan.version());
        }

        int affected = repo.updatePlanStatusWithVersion(planId, AppConstants.PLAN_COMMITTED, plan.version(), "", commitKey);
        if (affected == 0) {
            // 并发下版本已变：整体回滚
            throw new BusinessException("PLAN_STALE", "方案已被并发修改，提交回滚");
        }
        return getPlan(planId);
    }

    // -------------------- 撤销（未开工方案） --------------------
    public DispatchPlan cancel(long planId, Map<String, Object> body) {
        return runInTx(() -> {
            DispatchPlan plan = repo.lockPlan(planId);
            if (plan == null) {
                throw new BusinessException("PLAN_NOT_FOUND", "方案不存在：" + planId);
            }
            if (AppConstants.PLAN_CANCELLED.equals(plan.status())) {
                return getPlan(planId); // 幂等
            }
            // 已提交方案：仅当其任务都未开工（无作业中/已完成）才能撤销，并回退已派单任务
            if (AppConstants.PLAN_COMMITTED.equals(plan.status())) {
                List<PlanItem> items = repo.planItems(planId);
                for (PlanItem it : items) {
                    FarmTask t = repo.findTask(Long.parseLong(it.taskId()));
                    if (t != null && (AppConstants.TASK_WORKING.equals(t.status()) || AppConstants.TASK_DONE.equals(t.status()))) {
                        throw new BusinessException("PLAN_STARTED", "方案含已开工/已完成任务，不能撤销");
                    }
                }
                // 回退每个已派单任务为待派单并释放资源
                for (PlanItem it : items) {
                    long taskId = Long.parseLong(it.taskId());
                    FarmTask t = repo.findTask(taskId);
                    if (t != null && AppConstants.TASK_DISPATCHED.equals(t.status())) {
                        dispatchService.doCancelToPending(taskId, "批量方案撤销");
                    }
                }
            }
            int affected = repo.updatePlanStatusWithVersion(planId, AppConstants.PLAN_CANCELLED, plan.version(),
                    optText(body, "reason", "方案撤销"), null);
            if (affected == 0) {
                throw new BusinessException("PLAN_STALE", "方案已被并发修改，撤销回滚");
            }
            return getPlan(planId);
        });
    }

    // -------------------- 查询 --------------------
    public DispatchPlan getPlan(long planId) {
        DispatchPlan p = repo.findPlan(planId);
        if (p == null) {
            throw new BusinessException("PLAN_NOT_FOUND", "方案不存在：" + planId);
        }
        List<PlanItem> items = repo.planItems(planId);
        return new DispatchPlan(p.id(), p.title(), p.filterDate(), p.filterField(), p.status(),
                p.version(), p.expiresAt(), p.failDetail(), p.createdAt(), p.updatedAt(), items);
    }

    public List<DispatchPlan> allPlans() {
        return repo.allPlans();
    }

    // ==================== 内部辅助 ====================
    /** 在事务内执行；无事务模板（纯内存单测）时直接执行。 */
    private <T> T runInTx(Supplier<T> work) {
        if (txTemplate == null) {
            return work.get();
        }
        return txTemplate.execute(status -> work.get());
    }

    private DispatchPlan mustDraft(long planId) {
        DispatchPlan plan = repo.findPlan(planId);
        if (plan == null) {
            throw new BusinessException("PLAN_NOT_FOUND", "方案不存在：" + planId);
        }
        if (!AppConstants.PLAN_DRAFT.equals(plan.status())) {
            throw new BusinessException("PLAN_NOT_DRAFT", "仅草稿方案可预演/调整，当前状态：" + plan.status());
        }
        return plan;
    }

    private DispatchPlan lockDraft(long planId) {
        DispatchPlan plan = repo.lockPlan(planId);
        if (plan == null) {
            throw new BusinessException("PLAN_NOT_FOUND", "方案不存在：" + planId);
        }
        if (!AppConstants.PLAN_DRAFT.equals(plan.status())) {
            throw new BusinessException("PLAN_NOT_DRAFT", "仅草稿方案可提交，当前状态：" + plan.status());
        }
        return plan;
    }

    private static String optText(Map<String, Object> body, String key, String fallback) {
        Object v = body.get(key);
        return (v == null || v.toString().isBlank()) ? fallback : v.toString().trim();
    }

    private static LocalDateTime parseTime(String text) {
        String v = text.trim();
        for (DateTimeFormatter f : PARSERS) {
            try {
                return LocalDateTime.parse(v, f);
            } catch (Exception ignored) {
                // try next
            }
        }
        throw new BusinessException("INVALID_TIME", "无法解析时间：" + text);
    }

    /**
     * 内部信号：表示“方案应整批失败并落明细”。在提交事务内抛出以回滚主事务，
     * 由 {@link #commit} 捕获后在独立事务持久化失败状态，再对外抛出对应业务异常。
     */
    private static final class PlanFailedSignal extends RuntimeException {
        private final String code;
        private final String detail;
        private final int version;

        PlanFailedSignal(String code, String message, String detail, int version) {
            super(message);
            this.code = code;
            this.detail = detail;
            this.version = version;
        }
    }
}
