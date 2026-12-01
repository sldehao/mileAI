#!/bin/sh
# 统一从工程根目录启动完整客服，确保加载 .local 中的本机数据库配置。
set -eu
cd "$(dirname "$0")/.."
if command -v mvn >/dev/null 2>&1; then
  maven_cmd=$(command -v mvn)
else
  maven_cmd="$HOME/.m2/wrapper/dists/apache-maven-3.9.9-bin/4nf9hui3q3djbarqar9g711ggc/apache-maven-3.9.9/bin/mvn"
fi
exec "$maven_cmd" spring-boot:run '-Dspring-boot.run.arguments=--spring.profiles.active=mysql-tools --server.port=8080'
