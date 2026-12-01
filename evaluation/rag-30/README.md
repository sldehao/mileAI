# RAG 30题评测交付

- [评测报告](评测报告.md)：方法、命中率、召回率、规则准确率、错误类型和优化建议。
- [失败样例](failures.md)：13道未通过题，保留问题、标准知识、Top-5实际结果与RAG原始响应。
- `questions.json`：冻结的30道问题、标准来源ID、标准原文及必要要点。
- `run.json`：串行复测全部原始结果；`run-initial.json`：首轮结果，未删除或挑选最优回答。
- `results.csv`：可用Excel打开的30题明细；`failures.json`：机器可读失败样例。
- `environment.json`：配置、模型及源文件摘要；`provider-diagnostic.json`：上游429限流诊断。

复测Top-3命中18/20，宏平均Recall@3为90%；严格端到端通过17/30。
11题出现服务错误，不能把56.7%解释成不受故障影响的模型语义准确率。
已作答14题的14条引用全部可追溯；可追溯率不等同于整个系统回答正确率。

评测脚本在 `scripts/evaluate_rag.py`，报告生成脚本在 `scripts/render_rag_evaluation.py`。
本次没有修改业务Prompt、模型、索引或阈值来追求评分。业务优化建议尚未实施。
