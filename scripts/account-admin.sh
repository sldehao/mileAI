#!/bin/sh
# 从工程根目录执行；数据库密码通过环境变量读取，不写入命令行参数。
set -eu
cd "$(dirname "$0")/.."
connector="$HOME/.m2/repository/com/mysql/mysql-connector-j/8.3.0/mysql-connector-j-8.3.0.jar"
if [ ! -f target/classes/com/example/chat/account/AccountSecrets.class ]; then
  echo '请先运行 mvn -DskipTests compile' >&2
  exit 1
fi
exec java -cp "target/classes:$connector" scripts/AccountAdmin.java "$@"
