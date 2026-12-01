"""Real embeddings + pgvector acceptance. Run from project root; requires a running app."""
import json
import os
import subprocess
import urllib.request
from pathlib import Path

base = os.environ.get('APP_URL', 'http://localhost:8082').rstrip('/')
root = Path(__file__).resolve().parents[1]

def post(route, data):
    request = urllib.request.Request(base + route, json.dumps(data).encode(),
                                     {'Content-Type': 'application/json'}, method='POST')
    with urllib.request.urlopen(request, timeout=300) as response:
        return json.load(response)

imports = []
for name in ['faq-demo.md', 'faq-demo.txt']:
    response = subprocess.check_output(['curl', '--fail-with-body', '--silent', '--show-error', '--max-time', '60',
                                       base + '/api/knowledge/import', '-F',
                                       'file=@' + str(root / 'src/test/resources/faq' / name)])
    report = json.loads(response)
    result = post('/api/knowledge/index', {'documentId': report['documentId'],
                                         'chunkSize': report['parameters']['chunkSize'],
                                         'overlap': report['parameters']['overlap']})
    if result['indexedChunks'] != report['chunkCount']:
        raise RuntimeError('Indexed chunk count mismatch')
    imports.append(result)

cases = [
    ('买来的东西不想要了，怎么退回去？', '如何申请退货'),
    ('钱退了没有，在哪里看处理到哪一步？', '如何查询退款进度'),
    ('包裹走到哪里了？', '如何查询物流'),
    ('我要报销，购买凭证怎么开？', '如何申请发票'),
    ('想找个真人帮我处理', '如何联系人工'),
    ('快递说送到了，可我根本没有拿到', '物流显示签收但没收到怎么办'),
    ('退回去的快递费用谁出？', '退货运费由谁承担'),
    ('密码忘记了，账号登不进去怎么办？', '如何找回账户'),
]
results = []
for query, expected in cases:
    hits = post('/api/knowledge/search', {'query': query, 'topK': 3, 'minScore': -1})
    passed = any(hit['question'] == expected for hit in hits)
    results.append({'query': query, 'expected': expected, 'passed': passed, 'hits': hits})
    print(('PASS' if passed else 'FAIL') + ' ' + query)
passed = sum(case['passed'] for case in results)
output = {'imports': imports, 'topK': 3, 'passed': passed, 'total': len(cases),
          'hitRateAt3': passed / len(cases), 'cases': results}
path = root / 'target/retrieval-acceptance.json'
path.parent.mkdir(parents=True, exist_ok=True)
path.write_text(json.dumps(output, ensure_ascii=False, indent=2))
print(f'{passed}/{len(cases)} 命中，报告：{path}')
raise SystemExit(0 if passed == len(cases) else 1)
