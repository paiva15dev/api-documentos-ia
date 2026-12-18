/**
 * Cliente HTTP da API.
 *
 * Onde fica cada token:
 * - access token (15 min): só nesta variável, na memória. Nada de localStorage, que
 *   qualquer script injetado na página (XSS) conseguiria ler.
 * - refresh token (30 dias): num cookie httpOnly que o JavaScript nem enxerga. O
 *   navegador manda sozinho para /v1/auth/refresh.
 *
 * Quando a página recarrega, a memória zera; chamamos refresh() para pegar um novo
 * access token usando o cookie, e o usuário continua logado.
 */

export class ApiError extends Error {
  constructor(
    public readonly status: number,
    message: string,
  ) {
    super(message);
  }
}

type TokenResponse = { accessToken: string; tokenType: string; expiresIn: number };

let accessToken: string | null = null;
let refreshing: Promise<boolean> | null = null;
let onSessionExpired: () => void = () => {};

export function setSessionExpiredHandler(handler: () => void) {
  onSessionExpired = handler;
}

export function hasSession() {
  return accessToken !== null;
}

async function parseError(res: Response): Promise<ApiError> {
  let message = 'Algo deu errado. Tente de novo.';
  try {
    const body = await res.json();
    // Erros de validação do Spring vêm com "detail"; os nossos também.
    if (typeof body?.detail === 'string' && body.detail) message = body.detail;
  } catch {
    // corpo vazio ou não JSON: fica a mensagem genérica
  }
  if (res.status === 400 && message === 'Invalid request content.') message = 'Confira os campos preenchidos.';
  if (res.status === 429) {
    // A API diz em Retry-After quantos segundos faltam para liberar.
    const seconds = Number(res.headers.get('Retry-After'));
    const minutes = Math.ceil(seconds / 60);
    message =
      seconds > 0
        ? `Muitas tentativas. Tente de novo em ${minutes <= 1 ? '1 minuto' : `${minutes} minutos`}.`
        : 'Muitas tentativas. Espere alguns minutos e tente de novo.';
  }
  return new ApiError(res.status, message);
}

/**
 * Renova o access token usando o cookie.
 *
 * Detalhe importante: se cinco requisições recebem 401 ao mesmo tempo, não podemos
 * chamar /refresh cinco vezes. Cada refresh token vale uma vez só, e a API trata o
 * segundo uso como roubo e derruba todas as sessões. Por isso todas as chamadas
 * simultâneas esperam a MESMA promessa.
 */
export function refresh(): Promise<boolean> {
  if (!refreshing) {
    refreshing = (async () => {
      try {
        const res = await fetch('/v1/auth/refresh', { method: 'POST', credentials: 'same-origin' });
        if (!res.ok) {
          accessToken = null;
          return false;
        }
        accessToken = ((await res.json()) as TokenResponse).accessToken;
        return true;
      } catch {
        return false;
      } finally {
        refreshing = null;
      }
    })();
  }
  return refreshing;
}

export async function request<T>(path: string, init: RequestInit = {}, retry = true): Promise<T> {
  const headers = new Headers(init.headers);
  if (accessToken) headers.set('Authorization', `Bearer ${accessToken}`);
  if (init.body && typeof init.body === 'string') headers.set('Content-Type', 'application/json');

  const res = await fetch(path, { ...init, headers, credentials: 'same-origin' });

  // Token expirou: renova uma vez e repete a requisição.
  if (res.status === 401 && retry && !path.startsWith('/v1/auth/')) {
    if (await refresh()) return request<T>(path, init, false);
    onSessionExpired();
  }
  if (!res.ok) throw await parseError(res);
  if (res.status === 204) return undefined as T;
  return (await res.json()) as T;
}

// ---------- endpoints ----------

export type Me = { id: string; email: string; createdAt: string };

export async function register(email: string, password: string) {
  await request('/v1/auth/register', { method: 'POST', body: JSON.stringify({ email, password }) });
}

export async function login(email: string, password: string) {
  const res = await request<TokenResponse>('/v1/auth/login', {
    method: 'POST',
    body: JSON.stringify({ email, password }),
  });
  accessToken = res.accessToken;
}

export async function logout() {
  try {
    await request('/v1/auth/logout', { method: 'POST' });
  } finally {
    accessToken = null;
  }
}

export function getMe() {
  return request<Me>('/v1/me');
}

export type DocumentStatus = 'pending' | 'processing' | 'done' | 'failed';

export type DocumentItem = {
  id: string;
  filename: string;
  sizeBytes: number;
  status: DocumentStatus;
  error: string | null;
  pages: number | null;
  summary: string | null;
  category: string | null;
  tags: string[];
  aiModel: string | null;
  createdAt: string;
  processedAt: string | null;
};

export type DocumentPage = { items: DocumentItem[]; nextCursor: string | null };

export const MAX_UPLOAD_BYTES = 20 * 1024 * 1024;

export function listDocuments(cursor?: string | null) {
  const params = new URLSearchParams({ limit: '20' });
  if (cursor) params.set('cursor', cursor);
  return request<DocumentPage>(`/v1/documents?${params}`);
}

export function uploadDocument(file: File) {
  const form = new FormData();
  form.append('file', file);
  // Sem Content-Type manual: o navegador monta o multipart com o "boundary" certo.
  return request<DocumentItem>('/v1/documents', { method: 'POST', body: form });
}

export function deleteDocument(id: string) {
  return request<void>(`/v1/documents/${encodeURIComponent(id)}`, { method: 'DELETE' });
}

/**
 * O download precisa do token no cabeçalho, então não dá para usar um simples
 * <a href>. Baixamos o arquivo com fetch e entregamos ao navegador como Blob.
 */
export async function downloadDocument(doc: Pick<DocumentItem, "id" | "filename">) {
  const blob = await requestBlob(`/v1/documents/${encodeURIComponent(doc.id)}/file`);
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = doc.filename;
  a.click();
  setTimeout(() => URL.revokeObjectURL(url), 10_000);
}

async function requestBlob(path: string, retry = true): Promise<Blob> {
  const headers = new Headers();
  if (accessToken) headers.set('Authorization', `Bearer ${accessToken}`);
  const res = await fetch(path, { headers, credentials: 'same-origin' });
  if (res.status === 401 && retry) {
    if (await refresh()) return requestBlob(path, false);
    onSessionExpired();
  }
  if (!res.ok) throw await parseError(res);
  return res.blob();
}

// Só para os testes.
export function __setAccessTokenForTests(token: string | null) {
  accessToken = token;
}

export type SearchHit = {
  documentId: string;
  filename: string;
  category: string | null;
  /** Trecho com as palavras encontradas entre \u0002 e \u0003. */
  snippet: string;
  /** "texto": contém as palavras buscadas; "significado": só o assunto é parecido. */
  matchType: 'texto' | 'significado';
  score: number;
};

export function searchDocuments(q: string) {
  return request<{ query: string; items: SearchHit[] }>(`/v1/search?${new URLSearchParams({ q, limit: '10' })}`);
}

export const CATEGORY_LABEL: Record<string, string> = {
  contrato: 'Contrato',
  nota_fiscal: 'Nota fiscal',
  curriculo: 'Currículo',
  relatorio: 'Relatório',
  artigo: 'Artigo',
  juridico: 'Jurídico',
  financeiro: 'Financeiro',
  documento_pessoal: 'Documento pessoal',
  manual: 'Manual',
  outro: 'Outro',
};

/** Uma ocorrência do termo dentro de um PDF, com a página e o trecho em volta. */
export type Occurrence = {
  query: string;
  /** Quantas vezes o termo aparece no PDF (sem diferenciar maiúsculas e acentos). */
  total: number;
  /** Posição desta ocorrência, a partir de 0. */
  index: number;
  page: number | null;
  pages: number;
  /** Trecho com o termo entre \u0002 e \u0003. */
  snippet: string | null;
  /** false: o PDF não tem texto por página (escaneado ou enviado antes deste recurso). */
  searchable: boolean;
};

export function findInDocument(id: string, q: string, index = 0) {
  const params = new URLSearchParams({ q, index: String(index) });
  return request<Occurrence>(`/v1/documents/${id}/find?${params}`);
}
