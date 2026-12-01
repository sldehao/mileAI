# 最新：RAG 问答已接入（2026-11-02）

当前应用 http://localhost:8085，接口 POST /api/chat/rag。真实验收 5/5 通过。
FAQ 向量仍使用本地 BGE 和 faq_local_bge_questions；证据审查使用原有聊天模型。
用法、拒答机制和限制见 RAG使用说明.md，验收见 docs/rag-acceptance/result.json。
旧端口仍可能运行旧版本，请使用 8085。

---

# 当前状态：已切换本地 Embedding（2026-11-02）

最新应用地址为 http://localhost:8083；本地 Embedding 位于 http://127.0.0.1:11435。
当前使用 BAAI/bge-small-zh-v1.5，512 维，FAQ 问题索引模式。
PostgreSQL 端口 5433，当前数据库 faq_local_bge_questions，40 条向量、36 条 FAQ 已真实写入。
原定 Top-3 验收 8/8，额外问题 7/8；现货/库存口语问法仍有漏检。
启动说明和限制见 local-embedding/README.md，真实验收报告在 docs/local-embedding-acceptance/。
本地配置 .env.pgvector 已更新。仅 Embedding 不再依赖云额度，聊天模型配置未变。

---

以下为先前使用云模型时的运行记录（已被上述当前状态替代）：

# pgvector 实际运行记录（2026-11-02）

- 已将向量检索补丁合并到本工程。
- 原 PostgreSQL（5432）及 Redis 保持不变。
- 新容器：`ai-faq-vector-pgvector-1`，PostgreSQL 16，pgvector 0.8.1，监听 `127.0.0.1:5433`，健康检查通过。
- 正式库：`faq`，用户 `faq`；密码及连接配置保存在本地 `.env.pgvector`，已加入 Git 忽略，文件权限 600。
- 数据卷：`ai-faq-vector_faq-pgvector-data`。
- 独立测试库：`faq_vector_test`，只存合成测试向量，不是正式 FAQ。
- 正式库已创建 `faq_vectors` 及 HNSW 余弦索引；查询确认当前 0 条向量记录。
- 原工程服务已启动于 `http://localhost:8080`，36 条 FAQ 已上传、清洗并生成 37 块，JSON 在 `data/faq-imports/`。
- 真实索引调用返回 `EMBEDDING_QUOTA_EXHAUSTED`。上游 API 返回 HTTP 429，`insufficient_quota / credit_balance_exhausted`。
- 因模型额度不足，FAQ 向量写入和 8 个同义问法检索验收尚未完成。

## 验证证据

原工程构建成功；原有 27 项本地测试通过；新增额度错误测试通过。真实 pgvector 集成测试通过，验证了向量排序、阈值、重复写入、同源替换和模型配置不匹配拒绝。测试中的手工二维向量不能证明 Embedding 的语义质量。

## 补充额度后继续

如果继续使用当前配置的密钥并为其充值，当前运行服务无需修改密钥，可直接执行：

```bash
APP_URL=http://localhost:8080 python3 scripts/verify_retrieval.py
```

会生成向量并写入正式库，8 个同义问法全部在 Top-3 内命中才退出 0。真实报告在 `target/retrieval-acceptance.json`。

如果换密钥，需要在本地设置 EMBEDDING_API_KEY 并重新启动应用；不要把密钥发送到聊天中。重新启动时在同一终端加载本地数据库配置：

```zsh
set -a
source .env.pgvector
set +a
# 在本地设置 EMBEDDING_API_KEY 后再启动应用。
mvn spring-boot:run
```

管理容器时保持相同 Compose 项目名，避免创建第二套数据库：

```bash
docker compose --env-file .env.pgvector -p ai-faq-vector -f compose.pgvector.yml up -d --wait
```

检查记录数：

```bash
docker exec ai-faq-vector-pgvector-1 psql -U faq -d faq \
  -c 'SELECT count(*) FROM faq_vectors;'
```
