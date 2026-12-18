import { useState, type FormEvent } from 'react';

import * as api from '../api';
import { highlight } from '../highlight';

/**
 * Busca dentro de um PDF, como o Ctrl+F: mostra quantas vezes o termo aparece e uma
 * ocorrência por vez (com a página), sem baixar o documento inteiro. Anterior e
 * próxima pedem ao servidor só o trecho seguinte.
 */
export default function DocumentFind({ doc }: { doc: Pick<api.DocumentItem, 'id' | 'filename'> }) {
  const [query, setQuery] = useState('');
  const [result, setResult] = useState<api.Occurrence | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function go(q: string, index: number) {
    setLoading(true);
    setError(null);
    try {
      setResult(await api.findInDocument(doc.id, q, index));
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setLoading(false);
    }
  }

  function onSubmit(e: FormEvent) {
    e.preventDefault();
    const q = query.trim();
    if (q.length >= 2) go(q, 0);
  }

  const found = result && result.total > 0;

  return (
    <div className="find">
      <form className="search" onSubmit={onSubmit}>
        <input
          type="search"
          placeholder={`Buscar em ${doc.filename}`}
          value={query}
          minLength={2}
          maxLength={100}
          onChange={(e) => setQuery(e.target.value)}
          aria-label={`Buscar dentro de ${doc.filename}`}
        />
        <button type="submit" disabled={loading || query.trim().length < 2}>
          {loading ? 'Buscando…' : 'Buscar'}
        </button>
      </form>
      {error && <p className="error" role="alert">{error}</p>}

      {result && !result.searchable && (
        <p className="empty-result" role="status">
          Este PDF não tem texto pesquisável por página (é escaneado ou foi enviado antes desta função). Apague e envie
          de novo para pesquisar nele.
        </p>
      )}
      {result && result.searchable && !found && (
        <p className="empty-result" role="status">
          "<strong>{result.query}</strong>" não aparece neste PDF.
        </p>
      )}
      {found && (
        <div className="occurrence" aria-live="polite">
          <div className="occurrence-head">
            <span>
              <strong>{result.total}</strong> {result.total === 1 ? 'ocorrência' : 'ocorrências'} de "{result.query}"
            </span>
            <span className="page-tag">
              Página {result.page} de {result.pages}
            </span>
            <span className="hint">
              {result.index + 1} de {result.total}
            </span>
            <span className="occurrence-nav">
              <button
                type="button"
                className="secondary"
                disabled={loading || result.total < 2}
                onClick={() => go(result.query, result.index - 1)}
              >
                ‹ Anterior
              </button>
              <button
                type="button"
                className="secondary"
                disabled={loading || result.total < 2}
                onClick={() => go(result.query, result.index + 1)}
              >
                Próxima ›
              </button>
            </span>
          </div>
          <p className="occurrence-snippet">{highlight(result.snippet ?? '')}</p>
        </div>
      )}
    </div>
  );
}
