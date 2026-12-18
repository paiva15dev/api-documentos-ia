import { afterEach, describe, expect, it, vi } from 'vitest';

import * as api from './api';

function json(status: number, body: unknown) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

afterEach(() => {
  vi.restoreAllMocks();
  api.__setAccessTokenForTests(null);
});

describe('cliente da API', () => {
  it('renova o token uma vez e repete a requisição quando recebe 401', async () => {
    api.__setAccessTokenForTests('vencido');
    const fetchMock = vi
      .spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(json(401, {}))
      .mockResolvedValueOnce(json(200, { accessToken: 'novo', tokenType: 'Bearer', expiresIn: 900 }))
      .mockResolvedValueOnce(json(200, { id: '1', email: 'a@b.com', createdAt: '2026-01-01T00:00:00Z' }));

    const me = await api.getMe();

    expect(me.email).toBe('a@b.com');
    expect(fetchMock).toHaveBeenCalledTimes(3);
    const retry = fetchMock.mock.calls[2][1] as RequestInit;
    expect(new Headers(retry.headers).get('Authorization')).toBe('Bearer novo');
  });

  it('várias renovações simultâneas viram uma única chamada ao /refresh', async () => {
    const fetchMock = vi
      .spyOn(globalThis, 'fetch')
      .mockResolvedValue(json(200, { accessToken: 'novo', tokenType: 'Bearer', expiresIn: 900 }));

    const results = await Promise.all([api.refresh(), api.refresh(), api.refresh()]);

    expect(results).toEqual([true, true, true]);
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it('avisa que a sessão acabou quando o refresh falha', async () => {
    api.__setAccessTokenForTests('vencido');
    const expired = vi.fn();
    api.setSessionExpiredHandler(expired);
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(json(401, {})).mockResolvedValueOnce(json(401, {}));

    await expect(api.getMe()).rejects.toMatchObject({ status: 401 });
    expect(expired).toHaveBeenCalledOnce();
    expect(api.hasSession()).toBe(false);
  });

  it('mostra a mensagem de erro da API', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(json(401, { detail: 'Credenciais inválidas' }));
    await expect(api.login('a@b.com', 'x')).rejects.toThrow('Credenciais inválidas');
  });
});
