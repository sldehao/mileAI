# 工具调用测试与演示

本套件有 TC01–TC20 共 20 个独立 JUnit 测试，每条重新建隔离数据库并清理，不依赖执行顺序。测试数据只存在于 H2，不写入本地业务 MySQL，不要求 API Key 或业务 token。

## 一键复现

在原工程根目录执行（没有 mvnw 时使用已安装的 mvn）：

```sh
mvn -Dtest=AgentToolTwentyCasesTests test
python3 scripts/report_agent_tools.py
```

必须先运行 Maven，报告脚本只读取最近一次 Surefire 结果，不会重新执行测试。cases.json 是测试清单，results.json 是生成结果，均不是订单数据，不需要导入 MySQL。

## 三段演示

1. 正常查询与两步流程（TC01、TC02、TC11）：展示订单、售后以及 query_order → query_after_sales 的四条开始/结束事件。
2. 安全拒绝（TC04、TC05、TC07、TC08）：本人身份不能读其他用户数据，额外身份参数不能改变权限，也不能调用任意工具。
3. 失败恢复（TC14）：第一次售后工具返回 TOOL_TIMEOUT，总状态 PARTIAL_SUCCESS；重建服务/存储实例后使用同一 workflowId 恢复，第二次 SUCCEEDED。断言历史 8 条事件、2 次尝试以及第一次超时记录仍保留。

单独运行第三段：

```sh
mvn '-Dtest=AgentToolTwentyCasesTests#TC14' test
```

单条运行会覆盖该套件的 XML；需要生成完整报告时必须再运行全部 20 条。

恢复不是无限自动重试：客户端显式调用 resume；最多 5 次尝试（首次加 4 次恢复）。恢复重新查询订单以校验当前授权，只读工具允许再次执行。租约和执行令牌防止旧执行者覆盖新结果，不保证有副作用工具的 exactly-once。

本次未增加生产环境故障注入接口。连接异常只模拟业务查询连接失败，未覆盖轨迹存储整体宕机。租约用测试 SQL 置为过期来验证恢复条件，并非真的杀掉应用进程。当前聊天接口尚未挂载工具，因此不把这些结果称为完整自主 Agent 或自然语言选工具成功率。
