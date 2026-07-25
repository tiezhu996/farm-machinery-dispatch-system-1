# 农机调度管理系统

**项目类型标签：全栈Web应用**

农机调度管理系统 是 农业合作社与种植大户 的农机作业调度平台。

## 快速启动

首次启动前复制环境变量：

```bash
cp .env.example .env
docker compose up -d
```

访问地址：`http://localhost:18621`
后端健康检查：`http://localhost:19621/api/health`

## 主要功能

- 农机档案管理：编号、二维码、照片和状态筛选
- 作业任务调度：推荐空闲农机与驾驶员
- 实时地图轨迹：位置、轨迹回放和地块边界
- 作业统计报表：日报、月报和 Excel 导出
- 维修保养提醒：周期预警与记录追溯
- 驾驶员管理：证照、排班和评价
- 调度看板：待办、空闲、趋势和提醒

## Demo API

- `GET /api/health`：健康检查
- `GET /api/dashboard/overview`：调度看板聚合数据（农机、任务、轨迹、作业记录、保养提醒、驾驶员、看板与 7 日趋势），结构保持向后兼容
- `GET /api/reports/work/export`：模拟作业统计导出任务

## 调度闭环 API

任务状态统一为：**待派单 / 已派单 / 作业中 / 已完成 / 已取消**；面积单位为亩，工时单位为小时。

- `POST /api/tasks`：新建任务（body：`type,field,areaMu,estimatedHours,priority,windowStart,windowEnd`）
- `PUT /api/tasks/{taskId}`：编辑任务基础信息与时间窗
- `GET /api/tasks/{taskId}/recommendation`：按任务时间窗推荐不冲突的空闲农机与在岗驾驶员
- `POST /api/tasks/{taskId}/dispatch`：确认派单/改派（body：`machineCode,driverName,idempotencyKey`）
- `POST /api/tasks/{taskId}/start`：开工（待派单→作业中前需先派单）
- `POST /api/tasks/{taskId}/complete`：完工，释放资源
- `POST /api/tasks/{taskId}/cancel`：取消任务，释放资源
- `GET /api/dispatch/history?taskId=`：查看调度历史（不传 taskId 返回全量）

### 批量调度方案 API

方案生命周期为 **草稿 / 已提交 / 已失败 / 已撤销**，独立于任务五态；面积/工时单位不变（亩/小时）。

- `POST /api/plans`：按 `taskIds` 或 `filterDate/filterField` 选取待派单任务生成草稿，自动预演推荐/冲突/工时
- `GET /api/plans`：方案列表
- `GET /api/plans/{planId}`：方案详情（含各条目预演结论）
- `POST /api/plans/{planId}/preview`：重新预演（刷新推荐/冲突）
- `PUT /api/plans/{planId}/items/{taskId}`：人工调整某条目指派（`machineCode,driverName`），调整后自动重演
- `POST /api/plans/{planId}/commit`：**原子提交**（body：`version` 并发陈旧校验、`commitKey` 作用域幂等）
- `POST /api/plans/{planId}/cancel`：撤销方案（body：`version,reason`），回退未开工任务并释放资源

规则约束：

- 状态机流转受控（如已完成/已取消为终态，不能跳转到作业中；改派对已派单/作业中原地换资源且不改变任务状态）。
- 同一农机或驾驶员在重叠时间窗内不得同时被占用（已派单/作业中），冲突返回 `409`；未来已派单只占用其对应时间窗，与之**不重叠**的任务仍会被推荐。
- 无效资源拒绝：农机不存在/维修中、驾驶员不存在/休息均不可派单，返回 `400`。
- 幂等键作用域为 `(任务 + 动作 + 键)`：**不同任务或不同动作可复用同一键**，互不影响；同一作用域内并发/重试仅落一条历史并返回当前状态。
- 并发安全：每次调度在事务内对任务行加 `FOR UPDATE`，并按**全局一致顺序**（先农机后驾驶员、各自升序）锁定新旧资源行，消除两任务交换资源时的死锁；冲突判定采用当前读。
- 交换/竞争失败返回稳定业务冲突（`409 MACHINE_CONFLICT/DRIVER_CONFLICT/RESOURCE_BUSY`），事务整体回滚，**无半交换**（资源不会被两个有效任务同时占用）。
- 资源状态按“有效占用”重算：取消/完工/改派后，仅当资源无其它有效占用任务才置为空闲/可派单；维修中、休息为粘性状态，调度不覆盖。
- 未来预约不污染当前状态与看板：资源“当前占用”按**时间感知**判定（作业中，或已派单且时间窗覆盖此刻），未来时段的已派单预约不会把农机/驾驶员当作此刻在用，也不计入看板空闲统计。
- 同任务同键从派单转为改派**不再静默重放**：幂等作用域绑定到“当前动作”，`DISPATCH` 之后的同键调用因任务已派单被判定为 `REASSIGN`，会真正执行改派并新增一条历史；仅相同动作的重放才幂等返回。

批量调度方案规则：

- 预演同时考虑库中既有占用与**方案内部**条目相互占用；推荐仅给出时间窗内不冲突的资源。
- **原子提交**：全部条目在单事务内逐任务派单，任一失败整体回滚，逐任务写历史、资源状态与看板保持一致，**无半提交**。
- **方案过期或任一条目冲突 → 整批失败**：主事务回滚撤销任何半提交，随后在**独立事务**持久化“已失败”状态与失败明细（草稿与失败明细均可恢复）。
- 可撤销未开工方案：已提交但未开工（无作业中/已完成）的方案可撤销，已派单任务回退为待派单并释放资源；含已开工任务则拒绝（`409 PLAN_STARTED`）。
- 提交支持**作用域幂等**（`commitKey` 唯一，重放直接返回已提交方案，不重复派单）与**并发陈旧校验**（`version` 乐观锁，陈旧返回 `409 PLAN_STALE`）。

## 数据库演进与迁移

schema 由后端运行期迁移器 `SchemaMigrator` 统一管理，**首次建库与已有数据卷升级走同一路径**：

- 版本表 `schema_version` 记录已应用版本；每个版本在独立事务中执行，按序、幂等推进（当前最新 V10）。
- 旧卷原地加列/建表并回填（如旧 `recommended_machine/driver` → `machine_code/driver_name`、补时间窗、状态归一到五态），保留旧数据。
- V9 将 `dispatch_logs` 的幂等唯一约束从全局 `idempotency_key` 改为复合 `(task_id, action, idempotency_key)`，落实“任务+动作+键”作用域。
- V10 新增批量方案表 `dispatch_plans`（含 `status/version/expires_at/fail_detail/commit_key`，`commit_key` 唯一）与 `plan_items`（`(plan_id, task_id)` 唯一），支持方案生命周期、乐观锁与作用域幂等；旧库无损叠加，不影响既有数据。
- 不依赖 MySQL `/docker-entrypoint-initdb.d` 首次建库机制（`docker-compose` 已移除该挂载），`database/init.sql` 不再承载 schema。
- 演示数据由 `DemoSeeder` 独立负责，仅当 `SEED_DEMO=true`（默认 false）且目标表为空时插入，**绝不混入既有数据或升级流程**。
- 可恢复性：MySQL 的 DDL 会隐式提交，迁移的事务保护体现在版本内 DML 与版本号写入；某版本中途故障时，已执行的 DDL 已提交、但该版本号**不会写入** `schema_version`，重启后凭幂等 DDL（探测已存在列/表则跳过）从该版本重新应用继续推进，旧数据保留。

## 自动化验证

后端单元测试（无需数据库，默认执行）：

```bash
cd backend
mvn test
```

- `DispatchRulesTest`：状态机合法/非法流转、时间窗重叠（含首尾相接不冲突）、数量与时间窗校验。
- `DispatchServiceTest`：派单、冲突拒绝、幂等键按作用域可跨任务/跨动作复用、派单转改派同键不静默重放、无效资源、改派释放旧资源、作业中改派保持状态、完整生命周期、按有效占用重算资源。
- `PlanServiceTest`：草稿预演推荐/冲突/工时、原子提交、任一冲突整批失败无半提交、方案过期整批失败、并发陈旧校验、作用域幂等、撤销未开工方案回退任务。

真实 MySQL 集成测试（覆盖迁移/并发/重试/回滚/重启/中途故障/交换，需 Docker）：

```bash
cd backend
./run-it.sh
```

脚本复用 `mysql:8.0` 起一个临时库，通过环境变量 `IT_MYSQL_URL` 门控启用 `MysqlDispatchIT`；未设置时默认 `mvn test` 会跳过该集成测试。覆盖点：

- 首次建库迁移到最新版本、重启迁移幂等；
- 旧卷原地升级并保留旧数据、回填新列；
- 迁移事务内 DML 回滚且失败版本不落库、可重新应用恢复；
- **迁移步骤中途故障注入**：部分 DDL 已提交、版本未记录，重启后恢复至最新且旧数据保留；
- 幂等键 `(任务+动作+键)` 作用域：跨任务/跨动作复用互不影响，同作用域并发仅落一条；
- 时间窗推荐：非重叠窗口仍推荐已派单资源，重叠窗口不推荐；
- 未来预约不污染当前状态：未来时段的已派单不计入资源“当前占用”，当前时间窗内的派单才计入；
- 并发派同一资源只有一个成功；**并发交换资源无死锁、无半交换、失败为稳定业务冲突**；
- **V10 批量方案迁移**：`dispatch_plans/plan_items` 建表且版本推进至 V10；
- **批量方案原子提交**：全部条目派单、逐任务历史/资源一致；冲突或过期**整批失败且无半提交**，失败明细持久化可恢复；提交作用域幂等（同 `commitKey` 不重复派单）、并发陈旧校验（陈旧 `version` 被拒）；撤销已提交未开工方案回退任务并释放资源；
- 模拟重启后任务与资源状态一致。

## 本地开发方式

前端：

```bash
cd frontend
npm install
npm run dev
```

后端：

```bash
cd backend
mvn spring-boot:run
```

本地开发后端默认监听 `19621`，前端开发服务器已代理 `/api` 和 `/ws` 到该端口。

## 技术栈

| 分类 | 技术 |
| --- | --- |
| 前端 | Vue 3 + TypeScript + Vite + Element Plus |
| 后端 | Spring Boot 3 + Java 17 |
| 数据库 | MySQL 8.0 |
| 缓存 | Redis |
| 认证 | JWT + Spring Security |

## 项目目录结构

```text
.
├── frontend
│   ├── src
│   ├── Dockerfile
│   └── nginx.conf
├── backend
│   ├── src 或 app
│   └── Dockerfile
├── database
│   └── init.sql
├── docker-compose.yml
├── .env.example
└── README.md
```

## 环境变量说明

| 变量 | 说明 |
| --- | --- |
| COMPOSE_PROJECT_NAME | Compose 项目名，默认 cyfarmsched |
| FRONTEND_PORT | 前端映射端口，默认 18621 |
| BACKEND_PORT | 后端映射端口，默认 19621 |
| DB_PORT | MySQL 宿主机映射端口，默认 17621 |
| DB_NAME / DB_USER / DB_PASSWORD | 数据库连接信息 |
| JWT_SECRET | JWT 签名密钥 |

## Docker 部署说明

- Compose 顶层 `name: cyfarmsched`，并在 `.env` 中提供 `COMPOSE_PROJECT_NAME=cyfarmsched`，可在中文目录下启动。
- 前端容器通过 Nginx 托管静态资源，并将 `/api/` 反向代理到后端服务。
- 数据库和 Redis 使用命名卷持久化，避免绑定挂载中文路径。
- 常见问题：端口冲突时修改 `.env` 中的端口值后重新执行 `docker compose up -d`。

## License

MIT
