import { Fragment, useCallback, useEffect, useRef, useState, type DragEvent } from 'react';

import * as api from '../api';
import DocumentFind from '../components/DocumentFind';

const STATUS_LABEL: Record<api.DocumentStatus, string> = {
  pending: 'Na fila',
  processing: 'Processando',
  done: 'Pronto',
  failed: 'Falhou',
};

function formatSize(bytes: number) {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(0)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

export default function Documents() {
  const [items, setItems] = useState<api.DocumentItem[]>([]);
  const [cursor, setCursor] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [uploading, setUploading] = useState(false);
  const [dragging, setDragging] = useState(false);
  const [message, setMessage] = useState<{ kind: 'ok' | 'error'; text: string } | null>(null);
  const input = useRef<HTMLInputElement>(null);
  // Documentos com a busca interna aberta.
  const [finding, setFinding] = useState<Set<string>>(new Set());

  function toggleFind(id: string) {
    setFinding((prev) => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  }

  const load = useCallback(async (next?: string | null) => {
    setLoading(true);
    try {
      const page = await api.listDocuments(next);
      setItems((prev) => (next ? [...prev, ...page.items] : page.items));
      setCursor(page.nextCursor);
    } catch (err) {
      setMessage({ kind: 'error', text: (err as Error).message });
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    load();
  }, [load]);

  // Enquanto houver documento na fila ou processando, consulta de novo a cada 2 s.
  // Simples e suficiente aqui; com muitos usuários, o ideal seria o servidor avisar
  // (Server-Sent Events ou WebSocket) em vez de cada navegador perguntar.
  const waiting = items.some((d) => d.status === 'pending' || d.status === 'processing');
  useEffect(() => {
    if (!waiting) return;
    const timer = setInterval(async () => {
      try {
        const page = await api.listDocuments();
        const fresh = new Map(page.items.map((d) => [d.id, d]));
        setItems((prev) => prev.map((d) => fresh.get(d.id) ?? d));
      } catch {
        // tenta de novo no próximo ciclo
      }
    }, 2000);
    return () => clearInterval(timer);
  }, [waiting]);

  async function upload(file: File) {
    setMessage(null);
    // Checagens rápidas para avisar antes de enviar. Quem decide de verdade é a API.
    if (file.type && file.type !== 'application/pdf') {
      return setMessage({ kind: 'error', text: 'Envie um arquivo PDF.' });
    }
    if (file.size > api.MAX_UPLOAD_BYTES) {
      return setMessage({ kind: 'error', text: 'O arquivo passa do limite de 20 MB.' });
    }
    setUploading(true);
    try {
      const doc = await api.uploadDocument(file);
      const already = items.some((d) => d.id === doc.id);
      setItems((prev) => [doc, ...prev.filter((d) => d.id !== doc.id)]);
      setMessage({ kind: 'ok', text: already ? 'Você já tinha enviado este arquivo.' : `"${doc.filename}" enviado. Processando…` });
    } catch (err) {
      setMessage({ kind: 'error', text: (err as Error).message });
    } finally {
      setUploading(false);
      if (input.current) input.current.value = '';
    }
  }

  async function remove(doc: api.DocumentItem) {
    if (!window.confirm(`Apagar "${doc.filename}"? Isso não pode ser desfeito.`)) return;
    try {
      await api.deleteDocument(doc.id);
      setItems((prev) => prev.filter((d) => d.id !== doc.id));
      // A busca interna some junto (no servidor, o texto das páginas já foi apagado).
      setFinding((prev) => {
        const next = new Set(prev);
        next.delete(doc.id);
        return next;
      });
    } catch (err) {
      setMessage({ kind: 'error', text: (err as Error).message });
    }
  }

  async function download(doc: api.DocumentItem) {
    try {
      await api.downloadDocument(doc);
    } catch (err) {
      setMessage({ kind: 'error', text: (err as Error).message });
    }
  }

  function onDrop(e: DragEvent) {
    e.preventDefault();
    setDragging(false);
    const file = e.dataTransfer.files[0];
    if (file) upload(file);
  }

  return (
    <section className="card">
      <h2>Meus documentos</h2>
      <p className="muted">Envie um PDF para receber um resumo, uma categoria e poder buscar pelo conteúdo.</p>

      <div
        className={`dropzone${dragging ? ' active' : ''}`}
        onDragOver={(e) => {
          e.preventDefault();
          setDragging(true);
        }}
        onDragLeave={() => setDragging(false)}
        onDrop={onDrop}
      >
        {uploading ? (
          'Enviando…'
        ) : (
          <>
            Arraste um PDF aqui ou{' '}
            <button type="button" className="link" onClick={() => input.current?.click()}>
              escolha um arquivo
            </button>
            <span className="hint block">Até 20 MB</span>
          </>
        )}
        <input
          ref={input}
          type="file"
          accept="application/pdf,.pdf"
          hidden
          data-testid="file-input"
          onChange={(e) => e.target.files?.[0] && upload(e.target.files[0])}
        />
      </div>

      {message && (
        <p className={message.kind} role={message.kind === 'error' ? 'alert' : 'status'}>
          {message.text}
        </p>
      )}

      {items.length > 0 ? (
        <table className="docs">
          <thead>
            <tr>
              <th>Arquivo</th>
              <th>Tamanho</th>
              <th>Páginas</th>
              <th>Categoria</th>
              <th>Status</th>
              <th>Enviado em</th>
              <th aria-label="Ações" />
            </tr>
          </thead>
          <tbody>
            {items.map((d) => (
              <Fragment key={d.id}>
              <tr className={d.summary ? 'has-summary' : undefined}>
                <td className="filename" title={d.filename}>{d.filename}</td>
                <td>{formatSize(d.sizeBytes)}</td>
                <td>{d.pages ?? '–'}</td>
                <td>{d.category ? <span className="category">{api.CATEGORY_LABEL[d.category] ?? d.category}</span> : '–'}</td>
                <td>
                  <span className={`badge ${d.status}`} title={d.error ?? undefined}>{STATUS_LABEL[d.status]}</span>
                  {d.status === 'failed' && d.error && <span className="hint block">{d.error}</span>}
                </td>
                <td>{new Date(d.createdAt).toLocaleString('pt-BR', { dateStyle: 'short', timeStyle: 'short' })}</td>
                <td className="actions">
                  {d.status === 'done' && (
                    <button className="secondary" aria-expanded={finding.has(d.id)} onClick={() => toggleFind(d.id)}>
                      {finding.has(d.id) ? 'Fechar busca' : 'Buscar no PDF'}
                    </button>
                  )}
                  <button className="secondary" onClick={() => download(d)}>Baixar</button>
                  <button className="secondary danger" onClick={() => remove(d)}>Apagar</button>
                </td>
              </tr>
              {d.summary && (
                <tr className="summary-row">
                  {/* Texto gerado por IA a partir do arquivo do usuário: entra como texto
                      puro (o React escapa), nunca como HTML. */}
                  <td colSpan={7}>
                    <p className="summary">{d.summary}</p>
                    <div className="tags">
                      {d.tags.map((t) => (
                        <span key={t} className="tag">#{t}</span>
                      ))}
                      {d.aiModel === 'fake' ? (
                        <span className="hint demo" title="AI_PROVIDER=fake: o texto acima é só o começo do documento, sem IA">
                          prévia sem IA (modo demonstração)
                        </span>
                      ) : (
                        d.aiModel && <span className="hint">resumo gerado por {d.aiModel}</span>
                      )}
                    </div>
                  </td>
                </tr>
              )}
              {d.status === 'done' && finding.has(d.id) && (
                <tr className="find-row">
                  <td colSpan={7}>
                    <DocumentFind doc={d} />
                  </td>
                </tr>
              )}
              </Fragment>
            ))}
          </tbody>
        </table>
      ) : (
        !loading && <p className="muted small">Nenhum documento ainda.</p>
      )}

      {cursor && (
        <button className="secondary" disabled={loading} onClick={() => load(cursor)}>
          {loading ? 'Carregando…' : 'Carregar mais'}
        </button>
      )}
    </section>
  );
}
