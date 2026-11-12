import { useCallback, useEffect, useState, type FormEvent } from 'react';
import type { Session } from '../api/auth';
import { knowledgeApi, type FaqItem, type FaqWrite } from '../api/knowledge';

const initial: FaqWrite = { source: 'manual-faq.md', question: '', answer: '', chunkSize: 600, overlap: 80 };

/** FAQ 管理页：路由独立，支持关键词查询、服务端分页、创建、编辑和删除。 */
export function FaqAdminPage({ session }: { session: Session }) {
  const [data, setData] = useState<{ items: FaqItem[]; total: number }>({ items: [], total: 0 });
  const [page, setPage] = useState(1); const [keyword, setKeyword] = useState(''); const [query, setQuery] = useState('');
  const [draft, setDraft] = useState<FaqWrite>(initial); const [editing, setEditing] = useState<FaqItem | null>(null);
  const [loading, setLoading] = useState(false); const [saving, setSaving] = useState(false); const [error, setError] = useState('');
  const size = 8; const pages = Math.max(1, Math.ceil(data.total / size));
  const load = useCallback(async () => {
    setLoading(true); setError('');
    try { const result = await knowledgeApi.listFaqs(page, size, keyword, session.csrfToken); setData(result); }
    catch (cause) { setData({ items: [], total: 0 }); setError(cause instanceof Error ? cause.message : 'FAQ 列表加载失败'); }
    finally { setLoading(false); }
  }, [page, keyword, session.csrfToken]);
  useEffect(() => { void load(); }, [load]);
  function change<K extends keyof FaqWrite>(key: K, value: FaqWrite[K]) { setDraft(previous => ({ ...previous, [key]: value })); }
  function edit(item: FaqItem) { setEditing(item); setDraft({ source: item.source, question: item.question, answer: item.answer, chunkSize: item.chunkSize, overlap: item.overlap }); window.scrollTo({ top: 0, behavior: 'smooth' }); }
  function cancelEdit() { setEditing(null); setDraft(initial); }
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); if (saving) return; setSaving(true); setError('');
    try {
      if (editing) await knowledgeApi.updateFaq({ ...editing, ...draft }, session.csrfToken);
      else await knowledgeApi.createFaq(draft, session.csrfToken);
      cancelEdit(); setPage(1); await load();
    } catch (cause) { setError(cause instanceof Error ? cause.message : 'FAQ 保存失败'); }
    finally { setSaving(false); }
  }
  async function remove(item: FaqItem) {
    if (!window.confirm(`确认删除“${item.question}”吗？删除后会同步移除对应向量。`)) return;
    setSaving(true); setError('');
    try { await knowledgeApi.deleteFaq(item, session.csrfToken); if (data.items.length === 1 && page > 1) setPage(page - 1); else await load(); }
    catch (cause) { setError(cause instanceof Error ? cause.message : 'FAQ 删除失败'); }
    finally { setSaving(false); }
  }
  function search(event: FormEvent<HTMLFormElement>) { event.preventDefault(); setPage(1); setKeyword(query.trim()); }
  return <section className="faq-page"><div className="page-heading"><span className="eyebrow">人工客服工作台</span><h1>FAQ 管理</h1><p className="muted">修改后会重新分块、向量化并替换同来源知识；请避免同一来源同时保留多套分块参数。</p></div>
    <form className="faq-editor" onSubmit={submit}><h2>{editing ? '编辑 FAQ' : '新建 FAQ'}</h2><label>来源文件名<input value={draft.source} disabled={Boolean(editing) || saving} maxLength={200} onChange={event => change('source', event.target.value)} placeholder="例如：return-policy.md"/></label><label>问题<input value={draft.question} disabled={saving} maxLength={500} onChange={event => change('question', event.target.value)} required/></label><label>答案<textarea value={draft.answer} disabled={saving} maxLength={8000} rows={4} onChange={event => change('answer', event.target.value)} required/></label><div className="faq-parameters"><label>分块大小<input type="number" min="100" max="4000" value={draft.chunkSize} disabled={Boolean(editing) || saving} onChange={event => change('chunkSize', Number(event.target.value))}/></label><label>重叠大小<input type="number" min="0" max="3999" value={draft.overlap} disabled={Boolean(editing) || saving} onChange={event => change('overlap', Number(event.target.value))}/></label></div><div className="faq-editor-actions"><button className="primary" disabled={saving}>{saving ? '保存中…' : editing ? '保存修改' : '创建并入库'}</button>{editing && <button type="button" className="secondary" onClick={cancelEdit} disabled={saving}>取消编辑</button>}</div></form>
    <article className="faq-list-card"><div className="faq-list-head"><h2>FAQ 列表</h2><form onSubmit={search}><input value={query} maxLength={200} onChange={event => setQuery(event.target.value)} placeholder="搜索来源、问题或答案"/><button className="secondary">搜索</button></form></div>{error && <p className="error" role="alert">{error}</p>}<div className="table-wrap"><table><thead><tr><th>问题</th><th>来源 / 分块</th><th>答案</th><th>操作</th></tr></thead><tbody>{loading ? <tr><td colSpan={4}>正在加载…</td></tr> : data.items.length === 0 ? <tr><td colSpan={4}>暂无匹配 FAQ</td></tr> : data.items.map(item => <tr key={`${item.documentId}-${item.faqId}`}><td>{item.question}</td><td>{item.source}<small>{item.chunkSize} / {item.overlap}</small></td><td className="answer-cell">{item.answer}</td><td><button className="text-button" onClick={() => edit(item)} disabled={saving}>编辑</button><button className="danger-button" onClick={() => void remove(item)} disabled={saving}>删除</button></td></tr>)}</tbody></table></div><div className="pagination"><span>共 {data.total} 条，第 {page}/{pages} 页</span><div><button className="secondary" disabled={page <= 1 || loading} onClick={() => setPage(page - 1)}>上一页</button><button className="secondary" disabled={page >= pages || loading} onClick={() => setPage(page + 1)}>下一页</button></div></div></article>
  </section>;
}
