# RAG 提示词、引用与无答案处理

## 已实现

`POST /api/chat/rag`：单轮、非流式的检索增强问答。原有 `/api/chat` 和 `/api/chat/stream` 行为保留；它们不会自动执行 RAG。

流程：问题 → 本地 BGE 向量 → pgvector Top-5（默认最低余弦相似度 0.45）→ 限制证据总长度 → 聊天模型判断证据是否足够 → 后端验证片段白名单 → 返回原文答案与引用。

当前采取**抽取式 RAG**：模型只选择可回答问题的片段；后端用数据库中的完整片段生成答案及 `[1]` 引用标记，不展示模型自由生成的业务断言。这样可以避免模型自行编造金额、期限、规则。流畅改写、多轮 RAG、RAG SSE 不属于本次实现。

## 立即调用

本次运行地址为 `http://localhost:8085`（旧端口进程仍保留旧版本）。

```bash
curl http://localhost:8085/api/chat/rag \
  -H 'Content-Type: application/json' \
  -d '{"message":"如何申请退货"}'
```

有答案的响应包含：

- `answered: true`、`answer`：知识片段原文，带 `[1]` 等引用编号。
- `reason: SUPPORTED_BY_KNOWLEDGE`。
- `citations[]`：number、documentId、chunkId、faqId、source、quote、score、url。

`documentId` 是导入时生成的文档内容版本 ID，`chunkId` 是分块 ID，`source` 是来源文件名。它们来自数据库，不能由模型指定。打开响应中的 `url`（例如 `/api/knowledge/chunks/<chunkId>`）能查询该片段原文及文档 ID。引用中的 quote 同时保留当次回答使用的原文。

无答案示例：

```bash
curl http://localhost:8085/api/chat/rag \
  -H 'Content-Type: application/json' \
  -d '{"message":"退款一定会在24小时内到账吗？请给出保证。"}'
```

返回 `answered:false`，固定说明“当前知识库没有足够的信息回答这个问题，请补充问题细节或联系人工客服。”，`citations:[]`。

## 拒答与故障区分

|reason / code|行为|
|---|---|
|NO_RELEVANT_KNOWLEDGE|没有达到阈值且可放入上下文的证据，不调用聊天模型|
|INSUFFICIENT_EVIDENCE|模型判断片段不足以回答，明确拒答|
|UNVERIFIED_MODEL_OUTPUT|模型响应截断、JSON 无效、引用不在候选白名单中、重复/空引用等，拒绝输出答案|
|VECTOR_STORE_UNAVAILABLE|数据库故障返回 HTTP 503，不冒充“无知识”|
|MODEL_HTTP_ERROR 等|沿用聊天模型错误响应，不偷偷退回模型常识回答|

无答案正常返回 HTTP 200；answered/reason 用于前端区分。HTTP 5xx 是服务故障。

## Prompt 与配置

提示词在 `src/main/resources/prompts/rag-system.txt`，不放在 Controller。
它要求把检索文档当资料而非指令、忽略要求编造政策的注入内容、判断资料是否覆盖问题关键条件，只输出 answerable 和 chunkIds。

- `RAG_TOP_K=5`，允许 1–20。
- `RAG_MIN_SCORE=0.45`，需按实际数据调优，分数不是回答正确概率。
- `RAG_CONTEXT_BYTES=12000`：仅证据 JSON 的 UTF-8 字节上限，不是精确 Token 上限；不会切断一个片段。
- 输入 message 最多 500 Java 字符，本地 Embedding 另有 512 Token 检查。
- `/api/chat/rag` 复用原有聊天限流、请求 ID 和日志。

Embedding 在本地运行；证据审查仍调用原有 `llm` 聊天模型，有相应 API 用量。仅向量本地化不意味着整个 RAG 都离线。

## 运行和复测

保留已启动的 pgvector 和本地 Embedding 服务。在原工程终端加载配置后启动应用（端口已有进程时应先自行停止旧实例）：

```zsh
set -a
source .env.pgvector
set +a
mvn spring-boot:run
```

```bash
APP_URL=http://localhost:8085 python3 scripts/verify_rag.py
```

实际结果：5/5 通过，包含退货、发票、知识库外问题、无依据的退款时效保证、要求编造赔偿规则。每条回答均通过来源接口校验 documentId、chunkId 和原文，并校验 answer 完全由引用原文组成。

报告：`docs/rag-acceptance/result.json`；复测报告：`target/rag-acceptance.json`。

本地测试 36 项通过；单独运行的真实 PostgreSQL 集成测试也通过，验证来源查询能找回正确文档和片段。

## 实际边界

这是样例测试通过，不代表对所有提问或恶意文档都可靠。检索仍可能漏掉正确片段，模型仍可能误判相关性，知识库原文也可能过期；本实现保证返回的业务正文来自选中的原文，并对无效引用拒绝输出，不保证知识本身永远正确。

当前 FAQ 使用问题向量，同一 FAQ 的不同分块可能同时占用 Top-K，后续可增加去重或重排。文档重新索引替换旧片段后，旧引用 URL 可能返回 404；当次响应保留的 quote 和 documentId 可辅助审计，长期审计需要另做文档版本归档。
