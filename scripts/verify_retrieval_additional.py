"""Additional queries, separate from the initial eight used while selecting index text mode."""
import json, os, urllib.request
from pathlib import Path
cases = [
 ('下单时地址填错了还能改吗？','如何修改收货地址'),
 ('衣服穿着太小了怎么办？','商品尺码不合适怎么办'),
 ('拆开快递发现商品碎了，找谁处理？','收到破损商品怎么办'),
 ('我买的和寄来的不是同一件商品','收到错误商品怎么办'),
 ('优惠券已经过了使用期限还能恢复吗？','优惠券过期怎么办'),
 ('这件商品还有现货吗，在哪儿看？','如何查看库存'),
 ('我想换一个手机号登录','如何修改登录手机号'),
 ('开好的发票抬头写错了怎么改？','如何修改发票信息'),
]
base=os.environ.get('APP_URL','http://localhost:8085').rstrip('/')
results=[]
for query, expected in cases:
 req=urllib.request.Request(base+'/api/knowledge/search',json.dumps({'query':query,'topK':3,'minScore':-1}).encode(),{'Content-Type':'application/json'})
 with urllib.request.urlopen(req,timeout=60) as r:hits=json.load(r)
 passed=any(h['question']==expected for h in hits)
 results.append({'query':query,'expected':expected,'passed':passed,'hits':hits})
 print('PASS' if passed else 'FAIL',query)
passed=sum(c['passed'] for c in results)
path=Path(__file__).resolve().parents[1]/'target/retrieval-additional.json'
path.write_text(json.dumps({'passed':passed,'total':len(cases),'hitRateAt3':passed/len(cases),'cases':results},ensure_ascii=False,indent=2))
print(f'{passed}/{len(cases)}')
raise SystemExit(0 if passed==len(cases) else 1)
