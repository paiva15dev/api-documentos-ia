import { useEffect, useState } from 'react';

import * as api from '../api';
import { useAuth } from '../auth';
import Documents from './Documents';
import Search from './Search';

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

        <Documents />

        <Search />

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
