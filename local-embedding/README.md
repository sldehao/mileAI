# 本地中文 Embedding

模型：BAAI/bge-small-zh-v1.5，MIT，512 维，最大 512 Token。FastEmbed + ONNX Runtime 在本机 CPU 推理，不需要云 API 额度。首次下载依赖和模型需要联网，缓存后推理使用本地文件。

## 启动

```bash
python3 -m venv .venv-embedding
.venv-embedding/bin/python -m pip install -r local-embedding/requirements.txt
./local-embedding/start.sh
```

服务仅监听 `127.0.0.1:11435`，`GET /health` 查看状态；`POST /v1/embeddings` 返回兼容现有 Java 客户端的浮点向量。当前是单进程、串行推理的本地学习服务。

另一个终端启动 Java：

```zsh
set -a
source .env.pgvector
set +a
mvn spring-boot:run
```

本地环境配置：

- 应用端口 `8085`；旧的 `8080`、`8082` 进程仍保留旧配置，当前请使用 8085。
- Embedding 地址 `http://127.0.0.1:11435/v1/embeddings`。
- 模型 `BAAI/bge-small-zh-v1.5`，维度 512。
- `EMBEDDING_API_KEY=local-no-auth` 只是满足现有 Java 客户端校验的占位值，本地服务不需要真正的 API 密钥。
- 独立库 `faq_local_bge_questions`，数据库端口 5433。原来的 `faq` 和 5432 数据库保留。
- 分块 300 字符，重叠 40 字符。服务检查 Token 数，超过 512 会报错，不静默截断。
- 仅 Embedding 改为本地；聊天生成模型仍沿用原项目配置。

## 验收

```bash
APP_URL=http://localhost:8085 python3 scripts/verify_retrieval.py
```

报告：`target/retrieval-acceptance.json`。测试集为 8 个同义问法，检查正确 FAQ 是否位于 Top-3。样例命中率不能等同于所有真实问题的准确率。

模型文件位于 `.cache-embedding/`；Python 依赖在 `.venv-embedding/`；均已加入 Git 忽略。当前下载的 ONNX 来源 `Qdrant/bge-small-zh-v1.5`，固定 revision `46fbe35fd4374a00fee7de77dfddaeb6dd6a2c59`，下载后按仓库 LFS SHA256 校验。

参考：[FastEmbed 支持的模型](https://qdrant.github.io/fastembed/examples/Supported_Models/)。

## 本次实测结果

已完成真实入库：36 条 FAQ、40 个片段、每个向量 512 维。Markdown 18 块，TXT 22 块。

初始“问题+答案”索引在原 8 条验收问题上命中 6/8。调整为 `FAQ_VECTOR_TEXT_MODE=question` 后，同一组 Top-3 命中 8/8；另增一组未用于模式比较的 8 条问题，命中 7/8，“这件商品还有现货吗，在哪儿看？”未命中。两份报告都保留，不能将 8/8 解读为普遍准确率。

问题模式只对 FAQ 的问题文字生成检索向量，答案原文和分块元数据仍保存在库里。它适合“相似问题查答案”，并不等同于长文全文检索；同一 FAQ 的多个答案片段具有相同问题向量，可能占据多个 Top-K 位置。对通用文档可使用默认 question-answer 模式，或后续补充混合检索/重排。

Java 测试本轮 29 项通过、1 项外部数据库测试默认跳过；此前真实 pgvector 数据库测试已通过。Python 输入校验测试通过。

新增问题复测：`APP_URL=http://localhost:8085 python3 scripts/verify_retrieval_additional.py`。当前它会如实报告 7/8 并退出 1，不掩盖未命中项。
