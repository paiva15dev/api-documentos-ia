import { useEffect, useState } from 'react';

import * as api from '../api';
import { useAuth } from '../auth';

export default function Dashboard() {
  const { logout } = useAuth();
  const [me, setMe] = useState<api.Me | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    api.getMe().then(setMe).catch((err) => setError(err.message));
  }, []);

  return (
    <>
      <header className="topbar">
        <strong>Documentos IA</strong>
        <div className="row">
          {me && <span className="muted small">{me.email}</span>}
          <button className="secondary" onClick={() => logout()}>Sair</button>
        </div>
      </header>

      <main className="page">
        {error && <p className="error" role="alert">{error}</p>}

        <section className="card">
          <h2>Meus documentos</h2>
          <p className="muted">
            Envie um PDF para receber um resumo, uma categoria e poder buscar pelo conteúdo.
          </p>
          <div className="dropzone disabled" aria-disabled="true">
            O envio de PDFs chega na próxima etapa do projeto.
          </div>
        </section>

        <section className="card">
          <h2>Busca</h2>
          <input type="search" placeholder="Ex.: contratos com multa por atraso" disabled />
        </section>

        {me && (
          <section className="card">
            <h2>Conta</h2>
            <dl className="grid">
              <dt>E-mail</dt>
              <dd>{me.email}</dd>
              <dt>Criada em</dt>
              <dd>{new Date(me.createdAt).toLocaleDateString('pt-BR')}</dd>
            </dl>
          </section>
        )}
      </main>
    </>
  );
}
