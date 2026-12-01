#!/usr/bin/env python3
"""Render only case statuses from Surefire; do not export JVM properties or credentials."""
from pathlib import Path
import json
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
folder = root / 'evaluation/agent-tools-20'
cases = json.loads((folder / 'cases.json').read_text())
source = root / 'target/surefire-reports/TEST-com.example.chat.business.AgentToolTwentyCasesTests.xml'
suite = ET.parse(source).getroot()
actual = {t.attrib['name']: t for t in suite.findall('testcase')}
if len(actual) != 20 or set(actual) != {c['method'] for c in cases}:
    raise SystemExit('Expected exactly the 20 declared cases; refusing incomplete report')
rows = []
for c in cases:
    t = actual[c['method']]
    status = ('ERROR' if t.find('error') is not None else 'FAIL' if t.find('failure') is not None
              else 'SKIP' if t.find('skipped') is not None else 'PASS')
    rows.append({**c, 'status': status, 'seconds': float(t.attrib.get('time', '0'))})
passed = sum(r['status'] == 'PASS' for r in rows)
(folder / 'results.json').write_text(json.dumps({'source': str(source.relative_to(root)),
    'passed': passed, 'total': len(rows), 'cases': rows}, ensure_ascii=False, indent=2) + '\n')
lines = ['# 20 条工具调用用例报告', '', f'实际结果：{passed}/20 通过。结果来自 Surefire XML，不使用预填成功值。', '',
         '环境：隔离 H2（MySQL 模式）；真实 JDBC、Spring AI 工具回调、工具白名单、工作流和持久化轨迹。超时通过测试代理注入；连接故障由 JDBC 连接工厂抛出 SQLException。', '',
         '这是工具执行与编排测试，不评测模型自动选工具，不调用云 API、不修改本机 MySQL 业务数据，不修改 rag-30。', '',
         '| 编号 | 场景 | 预期 | 结果 |', '|---|---|---|---|']
lines += [f"| {r['id']} | {r['title']} | {r['expected']} | {r['status']} |" for r in rows]
(folder / '评测报告.md').write_text('\n'.join(lines) + '\n')
print(f'{passed}/20 passed; report: {folder / "评测报告.md"}')
raise SystemExit(0 if passed == 20 else 1)
