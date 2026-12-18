import { useState, type FormEvent } from 'react';
import { Link, useLocation } from 'react-router';

import PasswordInput from '../components/PasswordInput';
import { useAuth } from '../auth';

export default function Login() {
  const { login } = useAuth();
  const location = useLocation();
  const justRegistered = (location.state as { registered?: boolean } | null)?.registered;
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function onSubmit(e: FormEvent) {
    e.preventDefault();
    setError(null);
    setBusy(true);
    try {
      await login(email, password);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Não foi possível entrar.');
      setBusy(false);
    }
  }

  return (
    <main className="auth">
      <h1>Documentos IA</h1>
      <p className="muted">Resumos, categorias e busca nos seus PDFs.</p>
      <form className="card" onSubmit={onSubmit}>
        <h2>Entrar</h2>
        {justRegistered && <p className="ok">Conta criada. Agora é só entrar.</p>}
        <label>
          E-mail
          <input type="email" autoComplete="email" required value={email} onChange={(e) => setEmail(e.target.value)} />
        </label>
        <label>
          Senha
          <PasswordInput
            autoComplete="current-password"
            required
            value={password}
            onChange={(e) => setPassword(e.target.value)}
          />
        </label>
        {error && <p className="error" role="alert">{error}</p>}
        <button type="submit" disabled={busy}>{busy ? 'Entrando…' : 'Entrar'}</button>
        <p className="muted small">
          Não tem conta? <Link to="/cadastro">Criar conta</Link>
        </p>
      </form>
    </main>
  );
}
