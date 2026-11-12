import { useState, type FormEvent } from 'react';
import type { Session } from '../api/auth';
import { knowledgeApi, type ImportReport, type IndexResult, type SearchHit } from '../api/knowledge';

/** 人工客服知识库管理页：先导入，再确认向量入库；检索只用于核对召回效果。 */
export function KnowledgeAdminPage({ session }: { session: Session }) {
  const [file, setFile] = useState<File | null>(null); const [report, setReport] = useState<ImportReport | null>(null); const [indexed, setIndexed] = useState<IndexResult | null>(null);
  const [query, setQuery] = useState(''); const [hits, setHits] = useState<SearchHit[]>([]); const [pending, setPending] = useState(''); const [error, setError] = useState('');
  async function upload(event: FormEvent<HTMLFormElement>) { event.preventDefault(); if (!file) return; setPending('upload'); setError(''); setIndexed(null); try { setReport(await knowledgeApi.upload(file, session.csrfToken)); } catch (cause) { setError(cause instanceof Error ? cause.message : '文档导入失败'); } finally { setPending(''); } }
  async function index() { if (!report) return; setPending('index'); setError(''); try { setIndexed(await knowledgeApi.index(report, session.csrfToken)); } catch (cause) { setError(cause instanceof Error ? cause.message : '向量入库失败'); } finally { setPending(''); } }
  async function search(event: FormEvent<HTMLFormElement>) { event.preventDefault(); if (!query.trim()) return; setPending('search'); setError(''); try { setHits(await knowledgeApi.search(query.trim(), session.csrfToken)); } catch (cause) { setHits([]); setError(cause instanceof Error ? cause.message : '检索失败'); } finally { setPending(''); } }
  return <section className="knowledge-page admin-page"><div className="page-heading"><span className="eyebrow">人工客服工作台</span><h1>知识库管理</h1><p className="muted">上传 UTF-8 的 Markdown 或 TXT，确认分块结果后写入向量库。</p></div>
    <article className="admin-card"><h2>1. 导入文档</h2><form onSubmit={upload}><input type="file" accept=".md,.txt,text/markdown,text/plain" onChange={event => setFile(event.target.files?.[0] ?? null)} disabled={pending !== ''}/><button className="primary" disabled={!file || pending !== ''}>{pending === 'upload' ? '导入中…' : '导入并清洗'}</button></form>{report && <div className="report"><p>文件：{report.source}</p><p>FAQ：{report.faqCount} 条；分块：{report.chunkCount} 条；脱敏：{report.redactions} 处</p><p>参数：{report.parameters.chunkSize} 字符，重叠 {report.parameters.overlap} 字符</p><button className="primary" onClick={() => void index()} disabled={pending !== ''}>{pending === 'index' ? '向量入库中…' : '2. 写入向量库'}</button></div>}{indexed && <p className="success">已写入 {indexed.indexedChunks} 个向量，模型：{indexed.model}，维度：{indexed.dimensions}</p>}</article>
    <article className="admin-card"><h2>3. 验证检索</h2><form onSubmit={search}><input value={query} maxLength={2000} onChange={event => setQuery(event.target.value)} placeholder="输入相似问题验证 Top-K 召回" disabled={pending !== ''}/><button className="secondary" disabled={!query.trim() || pending !== ''}>{pending === 'search' ? '检索中…' : '检索'}</button></form>{hits.length > 0 && <ol className="search-results">{hits.map(hit => <li key={hit.chunkId}><strong>{hit.question}</strong><span>{hit.source} · {hit.score.toFixed(3)}</span><p>{hit.text}</p></li>)}</ol>}</article>
    {error && <p className="error" role="alert">{error}</p>}
  </section>;
}
