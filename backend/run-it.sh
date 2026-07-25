#!/usr/bin/env bash
# 用真实 MySQL 跑集成测试（迁移/并发/重试/回滚/重启）。
# 复用项目现有 docker（mysql:8.0），不引入任何新技术栈。
#
# 用法：
#   backend/run-it.sh            # 起临时 MySQL 容器并运行 MysqlDispatchIT
#
# 环境变量（可覆盖）：
#   IT_DB_PORT   宿主机映射端口（默认 13306）
#   IT_DB_NAME / IT_DB_USER / IT_DB_PASSWORD

set -euo pipefail
cd "$(dirname "$0")"

IT_DB_PORT="${IT_DB_PORT:-13306}"
IT_DB_NAME="${IT_DB_NAME:-cyfarm_it}"
IT_DB_USER="${IT_DB_USER:-it_user}"
IT_DB_PASSWORD="${IT_DB_PASSWORD:-it_pwd}"
IT_DB_ROOT="${IT_DB_ROOT:-it_root}"
CONTAINER="cyfarmsched-it-mysql"

cleanup() {
  echo "[run-it] 清理测试容器 ${CONTAINER}"
  docker rm -f "${CONTAINER}" >/dev/null 2>&1 || true
}
trap cleanup EXIT

echo "[run-it] 启动临时 MySQL 容器 ${CONTAINER} :${IT_DB_PORT}"
docker rm -f "${CONTAINER}" >/dev/null 2>&1 || true
docker run -d --name "${CONTAINER}" \
  -e MYSQL_ROOT_PASSWORD="${IT_DB_ROOT}" \
  -e MYSQL_DATABASE="${IT_DB_NAME}" \
  -e MYSQL_USER="${IT_DB_USER}" \
  -e MYSQL_PASSWORD="${IT_DB_PASSWORD}" \
  -p "${IT_DB_PORT}:3306" \
  mysql:8.0 --default-authentication-plugin=mysql_native_password >/dev/null

echo "[run-it] 等待 MySQL 就绪..."
ready=0
for i in $(seq 1 60); do
  # 用真实 SQL 查询（经 TCP，指定业务库与用户）确认已可稳定连接，而非仅 mysqladmin ping
  if docker exec "${CONTAINER}" mysql -h 127.0.0.1 -u"${IT_DB_USER}" -p"${IT_DB_PASSWORD}" "${IT_DB_NAME}" -e "SELECT 1" >/dev/null 2>&1; then
    ready=1
    break
  fi
  sleep 2
done
if [ "$ready" -ne 1 ]; then
  echo "[run-it] MySQL 启动超时" >&2
  exit 1
fi
# MySQL 初始化期间会重启一次，额外静置几秒，避免首批连接断链
sleep 5
echo "[run-it] MySQL 就绪"

export IT_MYSQL_URL="jdbc:mysql://127.0.0.1:${IT_DB_PORT}/${IT_DB_NAME}?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai"
export IT_MYSQL_USER="${IT_DB_USER}"
export IT_MYSQL_PASSWORD="${IT_DB_PASSWORD}"

echo "[run-it] 运行集成测试 MysqlDispatchIT"
mvn -o test -Dtest=MysqlDispatchIT -DfailIfNoTests=false
