/** 知识库 API：身份和 CSRF 始终由已登录会话提供，浏览器不保存额外访问令牌。 */
export interface Citation { number: number; documentId: string; chunkId: string; faqId: string; source: string; quote: string; score: number; url: string }
export interface KnowledgeAnswer { answered: boolean; answer: string; reason: string; citations: Citation[] }
export interface KnowledgeSource { documentId: string; chunkId: string; faqId: string; source: string; question: string; text: string }
export interface ImportReport { documentId: string; source: string; parameters: { chunkSize: number; overlap: number; unit: string; cleaningVersion: string }; faqCount: number; chunkCount: number; redactions: number }
export interface IndexResult { documentId: string; indexedChunks: number; model: string; dimensions: number }
export interface SearchHit { chunkId: string; faqId: string; source: string; question: string; text: string; score: number; documentId: string }
export interface FaqItem { documentId: string; chunkSize: number; overlap: number; faqId: string; source: string; question: string; answer: string }
export interface FaqPage { items: FaqItem[]; total: number; page: number; size: number }
export interface FaqWrite { source: string; question: string; answer: string; chunkSize: number; overlap: number }

async function request<T>(path: string, csrf: string, method = 'GET', body?: BodyInit): Promise<T> {
  const headers: Record<string, string> = { 'X-CSRF-Token': csrf };
  if (body && !(body instanceof FormData)) headers['Content-Type'] = 'application/json';
  const response = await fetch(path, { method, credentials: 'same-origin', headers, body });
  const data = await response.json().catch(() => ({} as { message?: string }));
  if (!response.ok) throw new Error(data.message || '知识库服务暂时不可用，请稍后重试');
  return data as T;
}

export const knowledgeApi = {
  ask: (message: string, csrf: string) => request<KnowledgeAnswer>('/api/chat/rag', csrf, 'POST', JSON.stringify({ message })),
  source: (chunkId: string, csrf: string) => request<KnowledgeSource>(`/api/knowledge/chunks/${encodeURIComponent(chunkId)}`, csrf),
  upload: (file: File, csrf: string) => { const form = new FormData(); form.append('file', file); return request<ImportReport>('/api/knowledge/import', csrf, 'POST', form); },
  index: (report: ImportReport, csrf: string) => request<IndexResult>('/api/knowledge/index', csrf, 'POST', JSON.stringify({ documentId: report.documentId, chunkSize: report.parameters.chunkSize, overlap: report.parameters.overlap })),
  search: (query: string, csrf: string) => request<SearchHit[]>('/api/knowledge/search', csrf, 'POST', JSON.stringify({ query, topK: 5, minScore: 0.45 })),
  listFaqs: (page: number, size: number, keyword: string, csrf: string) => request<FaqPage>(`/api/knowledge/faqs?page=${page}&size=${size}&keyword=${encodeURIComponent(keyword)}`, csrf),
  createFaq: (input: FaqWrite, csrf: string) => request<FaqItem>('/api/knowledge/faqs', csrf, 'POST', JSON.stringify(input)),
  updateFaq: (input: FaqItem, csrf: string) => request<FaqItem>(`/api/knowledge/faqs/${input.faqId}`, csrf, 'PUT', JSON.stringify(input)),
  deleteFaq: (item: FaqItem, csrf: string) => request<void>(`/api/knowledge/faqs/${item.faqId}?documentId=${item.documentId}&chunkSize=${item.chunkSize}&overlap=${item.overlap}`, csrf, 'DELETE'),
};
