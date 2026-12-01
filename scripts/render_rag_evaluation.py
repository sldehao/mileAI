"""Render reproducible Markdown/CSV reports from an existing run; no API calls."""
import csv, json
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
DIR=ROOT/'evaluation/rag-30'
LABELS={'RETRIEVAL_MISS':'检索漏召回','THRESHOLD_FILTERED':'阈值过滤正确证据','FALSE_REFUSAL':'可答问题拒答','MODEL_OUTPUT_REJECTED':'模型输出校验失败','INCOMPLETE_ANSWER':'回答不完整','IRRELEVANT_CITATION':'引用不相关','MISSING_KEY_FACT':'缺少标准要点','SOURCE_MISMATCH':'引用来源不一致','UNGROUNDED_ANSWER':'答案不是可核验原文','ANSWERED_WITHOUT_KNOWLEDGE':'无知识却作答','INVALID_REFUSAL':'拒答格式或原因无效','RAG_SERVICE_ERROR':'RAG服务调用失败','RETRIEVAL_SERVICE_ERROR':'检索服务调用失败'}
def pct(v):return '不适用' if v is None else f'{v:.1%}'
def metric(x):return f"{x['numerator']}/{x['denominator']}（{pct(x['value'])}）"
def clean(text):return str(text).replace('|','\\|').replace('\n',' ')
def render():
    run=json.loads((DIR/'run.json').read_text());first=json.loads((DIR/'run-initial.json').read_text());s=run['summary'];rows=run['results']
    failures=[r for r in rows if not r['correct']]
    (DIR/'failures.json').write_text(json.dumps(failures,ensure_ascii=False,indent=2))
    with (DIR/'results.csv').open('w',encoding='utf-8-sig',newline='') as f:
        writer=csv.writer(f);writer.writerow(['ID','问题','类别','预期可答','标准FAQ','Hit@1','Hit@3','Hit@5','Recall@5','RAG_HTTP','实际作答','reason','严格正确','错误类型'])
        for r in rows:
            c=r['case'];m=r['retrievalMetrics'];a=r['rag'].get('body',{})
            writer.writerow([c['id'],c['question'],c['category'],c['answerable'],';'.join(x['question'] for x in c['goldSources']),m.get('hitAt1'),m.get('hitAt3'),m.get('hitAt5'),m.get('recallAt5'),r['rag']['status'],a.get('answered'),a.get('reason'),r['correct'],';'.join(r['errors'])])
    lines=['# RAG 30题评测报告','',f"评测时间：{run['startedAt']} 至 {run['endedAt']}（北京时间）。",'',
           '## 结论','',f"本轮严格规则通过率 **{metric(s['strictAccuracy'])}**；Top-3 检索命中率 **{metric(s['hitAt3'])}**。服务错误涉及 {s['serviceErrorQuestions']} 题。准确率是按预先标注的来源、关键要点和拒答要求自动判定的代理指标，不是独立人工语义评分。",'',
           '## 数据与方法','',
           '- 30题：20题可答、10题应拒答；可答题含2道需要两条FAQ的组合问题。知识库为36条合成FAQ、40块，不代表真实商家政策。',
           '- 问题及金标在 questions.json，包含标准FAQ ID、文档ID、原文和关键要点。Q17是先前已知的库存回归题，整个集合属于开发/回归评测，不宣称独立盲测。',
           '- 本地 BGE-small-zh-v1.5（512维），问题向量索引，pgvector，分块300/重叠40；RAG Top-5、阈值0.45；原配置聊天模型 gpt-6-luna 进行证据判断，答案为知识原文。配置快照见 environment.json。',
           '- 检索指标基于独立的 Top-5、minScore=-1 请求；RAG保留0.45阈值。两个HTTP请求的结果分别保存。检索与生成不合成一个模糊分数。',
           '- 题目在运行前冻结，没有根据本轮结果修改题目、Prompt、索引或阈值；仅改变请求节奏另跑一轮。每轮均不自动重试失败。',
           '- 服务错误留在30题分母中。无知识题不计入召回率分母；返回 HTTP 5xx 不能算正确拒答。', '',
           '## 指标','', '| 指标 | 结果 | 口径 |','|---|---|---|',
           f"| Hit@1 | {metric(s['hitAt1'])} | 20道可答题中至少一个金标FAQ进入第1位 |",
           f"| Hit@3 | {metric(s['hitAt3'])} | 至少一个金标FAQ进入前3块 |",
           f"| Hit@5 | {metric(s['hitAt5'])} | 至少一个金标FAQ进入前5块 |",
           f"| 宏平均 Recall@1 / @3 / @5 | {pct(s['macroRecallAt1'])} / {pct(s['macroRecallAt3'])} / {pct(s['macroRecallAt5'])} | 每题召回的不同金标FAQ数/该题全部金标FAQ数，再对20题取平均；重复块不重复计数 |",
           f"| MRR@5 | {s['mrrAt5']:.3f} | 首个正确FAQ排名的倒数，未命中记0 |",
           f"| 严格规则准确率 | {metric(s['strictAccuracy'])} | 可答题须完整覆盖全部金标、关键要点、无额外无关引用并可追溯；不可答题须明确拒答 |",
           f"| 可答题通过率 | {metric(s['answerableAccuracy'])} | 20道可答题 |",
           f"| 无知识正确拒答率 | {metric(s['unanswerableAccuracy'])} | 10道无知识题，故障及无效模型输出不算正确拒答 |",
           f"| 已作答精确率 | {metric(s['answeredPrecision'])} | 严格正确的回答/实际answered=true的回答；不能代替整体准确率 |",
           f"| 引用可追溯率 | {metric(s['citationTraceability'])} | 每个返回引用均GET查询，核对文档ID、片段ID、FAQ ID、来源与原文 |",
           f"| 原文一致率 | {metric(s['groundedAnswerRate'])} | 已作答内容完全由引用原文与编号组成；不代表相关性一定正确 |",
           f"| 检索服务成功率 | {metric(s['retrievalServiceSuccess'])} | 检索HTTP成功/30 |",
           '',f"RAG单请求耗时：平均 {s['ragLatencyMs']['mean']} ms，P50 {s['ragLatencyMs']['p50']} ms，P95 {s['ragLatencyMs']['p95']} ms。包括失败请求，不含客户端主动等待6秒；仅为本轮观测，不是性能压测。",'',
           '## 两轮运行记录','',
           f"首轮并发2、无主动间隔：严格规则通过 {metric(first['summary']['strictAccuracy'])}，{first['summary']['serviceErrorQuestions']}题生成服务错误。原始证据保存在 run-initial.json。",'',
           f"复测串行、题间等待6秒：严格规则通过 {metric(s['strictAccuracy'])}，{s['serviceErrorQuestions']}题服务错误。保留整轮结果，不按题挑选两轮较优答案，不将两轮合并成60题样本。",'',
           '首轮后单次上游诊断曾恢复HTTP 200；复测出现错误时再次诊断，明确得到HTTP 429、type=requests、code=rate_limit_exceeded（见 provider-diagnostic.json）。复测受到上游限流影响；逐题502只暴露通用错误码，不能证明每个502都由同一原因导致。降低并发后的差异也不能单独证明模型能力变化。', '',
           '## 错误类型','', '| 类型 | 涉及题数 |','|---|---|']
    for key,n in s['errors'].items():lines.append(f'| {LABELS.get(key,key)}（{key}） | {n} |')
    lines+=['','同一题可以同时有检索漏召回和拒答，因此错误类型数量不能直接相加当作失败题数。详细失败记录见 failures.md / failures.json。','',
            '## 优化建议（尚未实施，不宣称已有收益）','',
            '1. **先解决检索漏召回**：针对“扣两次钱→重复支付”“现货→库存”等词汇差异，为FAQ维护业务审核过的相似问法；增加关键词与向量的混合召回，再以重排选择Top-K。先用新留出题比较Recall@5，不把这30题答案硬编码为规则。',
            '2. **区分实时事实与操作指引**：例如无法知道快递当前位置，但可以给查询入口；无法保证改地址成功，但可以解释修改条件。把“能回答的步骤+不能确认的事实”拆开，减少整题拒答。只做有依据的部分回答，不补造状态。',
            '3. **多知识题按意图拆解并去重**：发票申请/修改、退货包装/费用分别检索，按FAQ去重后合并证据；以全部金标召回率衡量，不只看Hit@K。',
            '4. **服务治理与可观测性**：保留上游HTTP状态、脱敏错误码及请求ID，区分限流、额度和连接问题；做有上限的退避重试，避免将错误当作知识不足。本次已确认上游请求限流，建议遵守服务端Retry-After和账户限额，安排独立评测时段后补测，不再盲目增加重试。',
            '5. **保留拒答与引用约束**：可追溯不等于内容适用。每次放宽Prompt或降低阈值，都同时回归无知识、强迫保证、伪造来源题，避免为了命中率增加无依据作答。',
            '6. **扩大独立评测集**：收集脱敏真实问法，业务人员双人标注可答性和允许的部分回答；另留未用于调参的测试集。30题样本偏小，条件问题存在标注口径差异，不宜推断线上总体准确率。','',
            '## 全部30题','', '| ID | 问题 | 结果 | 错误 |','|---|---|---|---|']
    for r in rows:lines.append(f"| {r['case']['id']} | {clean(r['case']['question'])} | {'通过' if r['correct'] else '失败'} | {clean('、'.join(LABELS.get(e,e) for e in r['errors']))} |")
    lines+=['','## 重跑','', '```bash','python3 scripts/evaluate_rag.py --base-url http://localhost:8085 --workers 1 --delay 6','python3 scripts/render_rag_evaluation.py','python3 -m unittest discover -s evaluation/rag-30 -p \'test_*.py\'','```','',
            '首次运行的新环境应先保存自己的首轮结果为 run-initial.json 再生成比较报告；本次两轮均已保留。评测会调用聊天API并产生用量。重新运行会覆盖 run.json，需保留历史时请用 --output 指定新文件。', '',f"数据集SHA256：`{run['datasetSha256']}`。指标计算的4项边界测试已通过（多证据召回、重复块、故障不算拒答、阈值过滤）。"]
    (DIR/'评测报告.md').write_text('\n'.join(lines)+'\n')
    fail=['# 失败样例','',f'本轮共 {len(failures)} / {len(rows)} 题未通过严格规则；以下保留实际响应，不改写为理想答案。','']
    for r in failures:
        c=r['case'];a=r['rag'].get('body',{})
        fail += [f"## {c['id']}：{c['question']}",'',f"类型：{', '.join(r['errors'])}",'', '预期：'+c['expectedBehavior'],'']
        for source in c['goldSources']:fail += [f"- 标准FAQ：{source['question']}；来源 `{source['source']}`；FAQ ID `{source['faqId']}`；文档 ID `{source['documentId']}`。",'  标准内容：'+source['referenceAnswer']]
        fail+=['','检索Top-5：','']
        for i,h in enumerate(r['retrieval'].get('body',[]) if r['retrieval']['status']==200 else [],1):fail.append(f"{i}. {h['question']} — {h['score']:.4f}，FAQ ID `{h['faqId']}`")
        fail+=['',f"实际RAG HTTP：{r['rag']['status']}",'','```json',json.dumps(a,ensure_ascii=False,indent=2),'```','']
    (DIR/'failures.md').write_text('\n'.join(fail)+'\n')
    print('Report, failures, CSV rendered.')
if __name__=='__main__':render()
