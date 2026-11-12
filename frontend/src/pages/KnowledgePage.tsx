import { useState, type FormEvent } from 'react';
import type { Session } from '../api/auth';
import { knowledgeApi, type KnowledgeAnswer, type KnowledgeSource } from '../api/knowledge';

/** 已登录用户的知识问答页：答案只能展示后端确认的引用片段。 */
export function KnowledgePage({ session }: { session: Session }) {
  const [question, setQuestion] = useState(''); const [pending, setPending] = useState(false);
  const [answer, setAnswer] = useState<KnowledgeAnswer | null>(null); const [error, setError] = useState('');
  const [source, setSource] = useState<KnowledgeSource | null>(null); const [sourceError, setSourceError] = useState('');
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); if (!question.trim() || pending) return;
    setPending(true); setError(''); setSource(null); setSourceError('');
    try { setAnswer(await knowledgeApi.ask(question.trim(), session.csrfToken)); } catch (cause) { setAnswer(null); setError(cause instanceof Error ? cause.message : '知识问答失败'); }
    finally { setPending(false); }
  }
  async function showSource(chunkId: string) {
    setSourceError('');
    try { setSource(await knowledgeApi.source(chunkId, session.csrfToken)); } catch (cause) { setSource(null); setSourceError(cause instanceof Error ? cause.message : '无法读取引用来源'); }
  }
  return <section className="knowledge-page"><div className="page-heading"><span className="eyebrow">知识问答</span><h1>从已导入资料中寻找答案</h1><p className="muted">回答附带可追溯的文档片段；知识库没有证据时会明确说明。</p></div>
    <form className="knowledge-form" onSubmit={submit}><label htmlFor="knowledge-question">你的问题</label><textarea id="knowledge-question" rows={3} maxLength={500} value={question} onChange={event => setQuestion(event.target.value)} placeholder="例如：退货申请需要准备哪些材料？" disabled={pending}/><div><span>{question.length}/500</span><button className="primary" disabled={pending || !question.trim()}>{pending ? '检索中…' : '查询知识库'}</button></div></form>
    {error && <p className="error" role="alert">{error}</p>}
    {answer && <article className={`knowledge-answer ${answer.answered ? '' : 'not-answered'}`}><span className="eyebrow">{answer.answered ? '基于知识库回答' : '暂无可靠依据'}</span><p>{answer.answer}</p>{answer.citations.length > 0 && <><h2>引用来源</h2><ol>{answer.citations.map(citation => <li key={citation.chunkId}><button className="citation" onClick={() => void showSource(citation.chunkId)}>[{citation.number}] {citation.source} · 相似度 {citation.score.toFixed(3)}</button></li>)}</ol></>}</article>}
    {sourceError && <p className="error" role="alert">{sourceError}</p>}
    {source && <article className="source-card"><span className="eyebrow">引用原文</span><h2>{source.source}</h2><strong>{source.question}</strong><p>{source.text}</p></article>}
  </section>;
}
