import { useState, type FormEvent, type ReactNode } from 'react';

import * as api from '../api';

/**
 * Destaca as palavras da busca no trecho. Monta elementos React (o texto continua
 * escapado); nada de dangerouslySetInnerHTML com texto vindo do documento.
 */
function highlight(text: string, query: string): ReactNode[] {
  const words = query
    .toLowerCase()
    .split(/\s+/)
    .filter((w) => w.length >= 3)
    .map((w) => w.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'));
  if (words.length === 0) return [text];
  const re = new RegExp(`(${words.join('|')})`, 'gi');
  return text.split(re).map((part, i) => (i % 2 === 1 ? <mark key={i}>{part}</mark> : part));
}

export default function Search() {
  const [query, setQuery] = useState('');
  const [results, setResults] = useState<api.SearchHit[] | null>(null);
  const [searched, setSearched] = useState('');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function onSubmit(e: FormEvent) {
    e.preventDefault();
    const q = query.trim();
    if (!q) return;
    setLoading(true);
    setError(null);
    try {
      const res = await api.searchDocuments(q);
      setResults(res.items);
      setSearched(res.query);
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setLoading(false);
    }
  }

  return (
    <section className="card">
      <h2>Busca</h2>
      <form className="search" onSubmit={onSubmit}>
        <input
          type="search"
          placeholder="Ex.: contratos com multa por atraso"
          value={query}
          maxLength={300}
          onChange={(e) => setQuery(e.target.value)}
          aria-label="Buscar nos documentos"
        />
        <button type="submit" disabled={loading || !query.trim()}>
          {loading ? 'Buscando…' : 'Buscar'}
        </button>
      </form>
      {error && <p className="error" role="alert">{error}</p>}

      {results && results.length === 0 && <p className="muted small">Nada encontrado para "{searched}".</p>}
      {results && results.length > 0 && (
        <ol className="results">
          {results.map((r) => (
            <li key={r.documentId}>
              <div className="result-head">
                <button type="button" className="link" onClick={() => api.downloadDocument({ id: r.documentId, filename: r.filename })}>
                  {r.filename}
                </button>
                {r.category && <span className="tag">{api.CATEGORY_LABEL[r.category] ?? r.category}</span>}
              </div>
              <p className="snippet">{highlight(r.snippet, searched)}</p>
            </li>
          ))}
        </ol>
      )}
      <p className="hint">Busca pelo significado e pelas palavras do texto, só nos seus documentos.</p>
    </section>
  );
}
