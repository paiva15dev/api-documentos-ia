import { useState, type FormEvent } from 'react';
import { Link, useNavigate } from 'react-router';

import PasswordInput from '../components/PasswordInput';
import * as api from '../api';

const MIN = 12;

export default function Register() {
  const navigate = useNavigate();
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [confirm, setConfirm] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function onSubmit(e: FormEvent) {
    e.preventDefault();
    setError(null);
    // Validar no front melhora a experiência, mas quem garante é a API:
    // qualquer um pode chamar a API direto, sem passar por esta tela.
    if (password.length < MIN) return setError(`A senha precisa de pelo menos ${MIN} caracteres.`);
    if (password !== confirm) return setError('As senhas não são iguais.');
    setBusy(true);
    try {
      await api.register(email, password);
      navigate('/login', { replace: true, state: { registered: true } });
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Não foi possível criar a conta.');
      setBusy(false);
    }
  }

  return (
    <main className="auth">
      <h1>Documentos IA</h1>
      <form className="card" onSubmit={onSubmit}>
        <h2>Criar conta</h2>
        <label>
          E-mail
          <input type="email" autoComplete="email" required value={email} onChange={(e) => setEmail(e.target.value)} />
        </label>
        <label>
          Senha
          <PasswordInput
            autoComplete="new-password"
            required
            minLength={MIN}
            maxLength={128}
            value={password}
            onChange={(e) => setPassword(e.target.value)}
          />
          <span className="hint">Pelo menos {MIN} caracteres. Uma frase longa é mais forte que símbolos.</span>
        </label>
        <label>
          Confirmar senha
          <PasswordInput
            autoComplete="new-password"
            required
            value={confirm}
            onChange={(e) => setConfirm(e.target.value)}
          />
        </label>
        {error && <p className="error" role="alert">{error}</p>}
        <button type="submit" disabled={busy}>{busy ? 'Criando…' : 'Criar conta'}</button>
        <p className="muted small">
          Já tem conta? <Link to="/login">Entrar</Link>
        </p>
      </form>
    </main>
  );
}
