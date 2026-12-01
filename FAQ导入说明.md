# Markdown / TXT FAQ 导入与分块

## 本次验收

36 条合成、无真实个人资料的客服 FAQ：Markdown 18 条 → 18 块；TXT 18 条 → 19 块，总计 37 块。示例不代表商家实际政策，上线前须替换并审核。

23 项测试全部通过，包含 WebTestClient multipart 上传两种文件并验证 JSON 落盘。测试无需模型密钥或 Redis。本次未调用 Embedding、未写入向量数据库、未将检索接入聊天。

## 参数记录

|参数|默认值|说明|
|---|---|---|
|FAQ_CHUNK_SIZE|600|每块回答正文最多 600 个 Unicode 码点|
|FAQ_CHUNK_OVERLAP|80|同一 FAQ 相邻块重叠 80 个码点|
|FAQ_IMPORT_DIRECTORY|./data/faq-imports|相对启动目录的输出路径|
|清洗版本|v1|输出报告包含此字段|
|文件上限|1 MiB|仅 UTF-8 .md / .txt|

Chunk 是适合检索的文本片段；Overlap 保留切分边界附近的上下文。短 FAQ 保留完整问答关系，不跨 FAQ 拼接；长回答优先在块末尾附近的标点或换行截断，问题保留为每块元数据。参数单位不是 Token；后续向量化应把问题和正文一起输入，并另行检查模型 Token 上限。

## 文档格式与清洗

Markdown 使用二至六级标题作为问题，后续正文作为答案；一级标题可作文件说明。TXT 使用 `Q:` / `A:`，也支持 `问:` / `答:`。无结构文本作为一个条目，再按长度分块。结构化文件空答案会报错。

清洗统一换行、移除 BOM、HTML 注释、script、HTML 标签、代码围栏标记和链接地址（保留可见文字），压缩多余空行。识别邮箱、中国大陆手机号、18 位身份证形式、常见 sk- 密钥形式并替换。规则不是完整 Markdown 解析器或完整脱敏系统，真实文档仍需人工复核姓名、地址、订单号等。

报告保存来源、稳定文档/FAQ/块 ID、分块参数、脱敏次数、清洗后的 FAQ 和分块内容。start/end 是清洗后回答正文的码点位置，end 不包含在区间中。同文件同内容同参数重复上传覆盖同一报告；内容变化会生成新报告，旧版本不会自动删除。

## 运行与导入

在本目录按现有 README 启动 Spring Boot，设置项目原有 LLM / Redis 环境变量。将下面端口改成实际服务端口：

```bash
curl -sS http://localhost:8082/api/knowledge/import \
  -F 'file=@src/test/resources/faq/faq-demo.md'
curl -sS http://localhost:8082/api/knowledge/import \
  -F 'file=@src/test/resources/faq/faq-demo.txt'
```

响应包含 faqCount、chunkCount、parameters、faqs、chunks，同时报告写入 data/faq-imports。新接口不自动提供生产鉴权，当前用于本地练习。

运行测试：`mvn -o test`。验收 JSON 在 `target/import-acceptance/`；测试上传的临时目录自动清理。

## 工程位置

已将已有补丁合并至原工程 `/Users/nan/workspace/project/ai`，可直接在本目录运行测试和启动服务。
