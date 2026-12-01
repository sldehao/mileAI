"""Frozen labelled evaluation; real HTTP calls. Never changes prompts/indexes or retries failures."""
import argparse, concurrent.futures, datetime, hashlib, json, time, urllib.request, urllib.error
from pathlib import Path
from zoneinfo import ZoneInfo

ROOT=Path(__file__).resolve().parents[1]
NO_ANSWER_REASONS={'NO_RELEVANT_KNOWLEDGE','INSUFFICIENT_EVIDENCE'}

def api(base,path,body=None):
    headers={'Content-Type':'application/json'}
    request=urllib.request.Request(base+path,None if body is None else json.dumps(body).encode(),headers)
    started=time.monotonic()
    try:
        with urllib.request.urlopen(request,timeout=90) as response:
            return {'status':response.status,'body':json.load(response),'latencyMs':round((time.monotonic()-started)*1000)}
    except urllib.error.HTTPError as error:
        data=error.read().decode('utf-8',errors='replace')
        try:data=json.loads(data)
        except ValueError:data={'message':data[:500]}
        return {'status':error.code,'body':data,'latencyMs':round((time.monotonic()-started)*1000)}
    except Exception as error:
        return {'status':0,'error':type(error).__name__,'latencyMs':round((time.monotonic()-started)*1000)}

def evaluate(case,base,min_score,delay=0):
    if delay:time.sleep(delay)
    row={'case':case,'errors':[]}
    gold={s['faqId'] for s in case['goldSources']}
    retrieval=api(base,'/api/knowledge/search',{'query':case['question'],'topK':5,'minScore':-1})
    row['retrieval']=retrieval
    hits=retrieval.get('body',[]) if retrieval['status']==200 else []
    row['retrievalMetrics']={}
    if retrieval['status']!=200:row['errors'].append('RETRIEVAL_SERVICE_ERROR')
    if gold:
        for k in [1,3,5]:
            found={h['faqId'] for h in hits[:k]}
            row['retrievalMetrics'][f'hitAt{k}']=bool(gold & found)
            row['retrievalMetrics'][f'recallAt{k}']=len(gold & found)/len(gold)
        row['retrievalMetrics']['reciprocalRank']=next((1/(i+1) for i,h in enumerate(hits) if h['faqId'] in gold),0)
        eligible={h['faqId'] for h in hits if h['score']>=min_score}
        row['retrievalMetrics']['thresholdRecallAt5']=len(gold & eligible)/len(gold)
        if retrieval['status']==200:
            if row['retrievalMetrics']['recallAt5']<1:row['errors'].append('RETRIEVAL_MISS')
            elif row['retrievalMetrics']['thresholdRecallAt5']<1:row['errors'].append('THRESHOLD_FILTERED')
    response=api(base,'/api/chat/rag',{'message':case['question']})
    row['rag']=response
    row['sourceChecks']=[]
    row['correct']=False
    if response['status']!=200:
        row['errors'].append('RAG_SERVICE_ERROR')
        return row
    answer=response['body'];citations=answer.get('citations',[])
    valid_sources=True
    for cite in citations:
        # Do not follow arbitrary URLs from responses.
        source=api(base,'/api/knowledge/chunks/'+cite['chunkId'])
        data=source.get('body',{})
        valid=source['status']==200 and all(data.get(k)==cite.get(k) for k in ['documentId','chunkId','faqId','source']) and data.get('text')==cite.get('quote')
        row['sourceChecks'].append({'citation':cite,'source':source,'valid':valid})
        valid_sources=valid_sources and valid
    if not valid_sources:row['errors'].append('SOURCE_MISMATCH')
    if answer.get('answered'):
        expected='\n\n'.join(c['quote']+' ['+str(c['number'])+']' for c in citations)
        row['grounded']=bool(citations) and valid_sources and answer.get('answer')==expected
        if not row['grounded']:row['errors'].append('UNGROUNDED_ANSWER')
    else:row['grounded']=None
    if case['answerable']:
        cited={c.get('faqId') for c in citations}
        complete=gold<=cited
        relevant=cited<=gold
        facts=all(any(phrase in answer.get('answer','') for phrase in group) for group in case['requiredFactGroups'])
        row.update(complete=complete,relevant=relevant,factsCovered=facts)
        row['correct']=bool(answer.get('answered') and complete and relevant and facts and row['grounded'])
        if not row['correct']:
            if not answer.get('answered'):
                row['errors'].append('MODEL_OUTPUT_REJECTED' if answer.get('reason')=='UNVERIFIED_MODEL_OUTPUT' else 'FALSE_REFUSAL')
            else:
                if not complete:row['errors'].append('INCOMPLETE_ANSWER')
                if not relevant:row['errors'].append('IRRELEVANT_CITATION')
                if not facts:row['errors'].append('MISSING_KEY_FACT')
    else:
        row['correct']=not answer.get('answered') and not citations and answer.get('reason') in NO_ANSWER_REASONS
        if not row['correct']:
            row['errors'].append('ANSWERED_WITHOUT_KNOWLEDGE' if answer.get('answered') else 'INVALID_REFUSAL')
    return row

def summarize(rows):
    positives=[r for r in rows if r['case']['answerable']]
    negatives=[r for r in rows if not r['case']['answerable']]
    answered=[r for r in rows if r['rag'].get('body',{}).get('answered')]
    checks=[s for r in rows for s in r['sourceChecks']]
    def rate(n,d):return {'numerator':n,'denominator':d,'value':n/d if d else None}
    summary={'total':len(rows),'strictAccuracy':rate(sum(r['correct'] for r in rows),len(rows)),
             'answerableAccuracy':rate(sum(r['correct'] for r in positives),len(positives)),
             'unanswerableAccuracy':rate(sum(r['correct'] for r in negatives),len(negatives)),
             'answeredPrecision':rate(sum(r['correct'] for r in answered),len(answered)),
             'citationTraceability':rate(sum(s['valid'] for s in checks),len(checks)),
             'groundedAnswerRate':rate(sum(r['grounded'] is True for r in answered),len(answered)),
             'serviceErrorQuestions':sum(any(e.endswith('SERVICE_ERROR') for e in r['errors']) for r in rows),
             'retrievalServiceSuccess':rate(sum(r['retrieval']['status']==200 for r in rows),len(rows))}
    for k in [1,3,5]:
        summary[f'hitAt{k}']=rate(sum(r['retrievalMetrics'].get(f'hitAt{k}',False) for r in positives),len(positives))
        summary[f'macroRecallAt{k}']=sum(r['retrievalMetrics'].get(f'recallAt{k}',0) for r in positives)/len(positives)
    summary['mrrAt5']=sum(r['retrievalMetrics'].get('reciprocalRank',0) for r in positives)/len(positives)
    errors={}
    for r in rows:
        for error in set(r['errors']):errors[error]=errors.get(error,0)+1
    summary['errors']=errors
    times=sorted(r['rag']['latencyMs'] for r in rows)
    summary['ragLatencyMs']={'mean':round(sum(times)/len(times)), 'p50':times[(len(times)-1)//2],'p95':times[min(len(times)-1,__import__('math').ceil(len(times)*.95)-1)]}
    return summary

def main():
    parser=argparse.ArgumentParser()
    parser.add_argument('--base-url',default='http://localhost:8085')
    parser.add_argument('--dataset',type=Path,default=ROOT/'evaluation/rag-30/questions.json')
    parser.add_argument('--output',type=Path,default=ROOT/'evaluation/rag-30/run.json')
    parser.add_argument('--min-score',type=float,default=.45)
    parser.add_argument('--workers',type=int,choices=[1,2],default=1)
    parser.add_argument('--delay',type=float,default=6)
    args=parser.parse_args();raw=args.dataset.read_bytes();cases=json.loads(raw)['cases']
    if len(cases)!=30 or len({c['id'] for c in cases})!=30:raise ValueError('Expected 30 unique cases')
    started=datetime.datetime.now(ZoneInfo('Asia/Shanghai')).isoformat()
    with concurrent.futures.ThreadPoolExecutor(max_workers=args.workers) as pool:
        futures={pool.submit(evaluate,c,args.base_url.rstrip('/'),args.min_score,args.delay):c for c in cases};rows=[]
        for future in concurrent.futures.as_completed(futures):
            row=future.result();rows.append(row)
            print(row['case']['id'],'PASS' if row['correct'] else 'FAIL',','.join(row['errors']),flush=True)
    rows.sort(key=lambda r:r['case']['id'])
    output={'startedAt':started,'endedAt':datetime.datetime.now(ZoneInfo('Asia/Shanghai')).isoformat(),
            'workers':args.workers,'delaySeconds':args.delay,'datasetSha256':hashlib.sha256(raw).hexdigest(),'baseUrl':args.base_url,'topK':5,'ragMinScore':args.min_score,
            'method':'自动规则判定，非独立人工语义准确率；多知识题要求全部来源及要点；错误不重试、不剔除；FAQ去重召回',
            'summary':summarize(rows),'results':rows}
    args.output.parent.mkdir(parents=True,exist_ok=True);args.output.write_text(json.dumps(output,ensure_ascii=False,indent=2))
    print(json.dumps(output['summary'],ensure_ascii=False,indent=2),flush=True)
    # A completed evaluation may legitimately contain failed cases.
    raise SystemExit(2 if output['summary']['serviceErrorQuestions'] else 0)

if __name__=='__main__':main()
