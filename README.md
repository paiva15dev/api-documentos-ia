# API de documentos com IA

API que recebe PDFs, processa cada um em segundo plano e devolve resumo, classificação e busca semântica sobre o conteúdo. É um projeto de portfólio feito em etapas, com foco em **escala** (muitos usuários ao mesmo tempo) e **segurança** (os dados de cada usuário só são vistos por ele).

## Stack

- Java 21 e Spring Boot 4
- PostgreSQL 17 com pgvector (dados e embeddings)
- Flyway (migrations) e HikariCP (pool de conexões)
- Spring Security com JWT e senhas em Argon2id
- Redis (rate limit; depois, cache)
- Testcontainers (testes contra Postgres e Redis de verdade)
- Front: React 19, Vite e TypeScript, servido por nginx
- Próximas etapas: RabbitMQ, storage S3/MinIO

## Como rodar

Pré-requisitos: Docker e Java 21.

```bash
cp .env.example .env        # ajuste a senha e gere o JWT_SECRET
docker compose up -d --build
```

Abra http://localhost:3000 para usar o front. A API responde direto em http://localhost:8080 (`curl localhost:8080/health`).

Para rodar só o banco e a API pela IDE:

```bash
docker compose up -d postgres redis
export JWT_SECRET=$(openssl rand -base64 48)
./mvnw spring-boot:run
```

Front em modo desenvolvimento (com a API rodando em localhost:8080):

```bash
cd web
npm install
npm run dev   # http://localhost:5173
```

Testes (a API precisa do Docker rodando):

```bash
./mvnw verify
cd web && npm test
```

## Endpoints disponíveis

| Rota | Para que serve |
| --- | --- |
| `POST /v1/auth/register` | Cria a conta (`email`, `password` com 12 a 128 caracteres) |
| `POST /v1/auth/login` | Devolve o `accessToken` (15 min) e grava o refresh token (30 dias) num cookie httpOnly |
| `POST /v1/auth/refresh` | Usa o cookie para emitir um access token novo e troca o cookie (o antigo deixa de valer) |
| `POST /v1/auth/logout` | Revoga o refresh token e apaga o cookie |
| `GET /v1/me` | Dados da conta logada (precisa de `Authorization: Bearer <token>`) |
| `GET /health` | A API está de pé |
| `GET /health/liveness` | O processo está vivo (o orquestrador reinicia se falhar) |
| `GET /health/readiness` | A réplica pode receber tráfego (inclui o banco) |

## Front-end

Fica em `web/`. Tem cadastro, login e o painel do usuário; upload, lista e busca entram junto com as etapas da API.

- **Tokens fora do alcance de scripts**: o access token fica só na memória e o refresh token num cookie `HttpOnly`, `Secure`, `SameSite=Strict`. Nada vai para o `localStorage`, que qualquer script injetado (XSS) conseguiria ler.
- **Sessão sobrevive ao recarregar**: ao abrir a página, o front chama `/v1/auth/refresh` e o cookie devolve um access token novo.
- **Renovação automática e sem corrida**: quando a API responde 401, o front renova o token uma vez e repete a chamada. Várias renovações simultâneas viram uma única chamada, porque cada refresh token vale uma vez só e um segundo uso derruba todas as sessões.
- **Mesma origem**: o nginx serve o front e repassa `/v1` para a API (no desenvolvimento, quem faz isso é o Vite). Não há CORS para configurar e o cookie funciona.
- **Cabeçalhos de segurança no nginx**: Content-Security-Policy restrita à própria origem, `nosniff`, `no-referrer` e bloqueio de iframe.
- **IP real do cliente**: o nginx substitui o `X-Forwarded-For` pelo IP que chegou nele, e a API só confia nesse cabeçalho porque está atrás do nginx. Sem isso, todos os usuários teriam o IP do nginx e o rate limit por IP bloquearia todo mundo junto.

## Roteiro

- [x] 1. Base: Spring Boot, Docker Compose, CI, migrations e health checks
- [x] 2. Autenticação: cadastro, login, JWT, Argon2id, rate limit no login
- [ ] 3. Upload com dono: validação, storage, Row Level Security, testes de IDOR
- [ ] 4. Fila e workers: RabbitMQ, retries, idempotência, dead letter queue
- [ ] 5. IA: extração de texto, resumo e classificação, defesa contra prompt injection
- [ ] 6. Busca semântica: chunks, embeddings, pgvector com HNSW
- [ ] 7. Escala: pool, cache, cotas, teste de carga com k6
- [ ] 8. Privacidade: criptografia envelope, retenção, export e exclusão (LGPD)
- [ ] 9. Deploy público

## Decisões da etapa 1

- **Pool de conexões limitado** (`DB_POOL_SIZE`, padrão 10): cada réplica abre poucas conexões, então dá para subir várias réplicas sem esgotar o Postgres.
- **`open-in-view: false`**: a conexão com o banco é devolvida ao pool assim que o serviço termina, e não fica presa enquanto a resposta é enviada.
- **Flyway dono do schema** e Hibernate só valida: toda mudança no banco é uma migration versionada e revisável.
- **Health sem detalhes**: `/health` não revela versões nem infraestrutura para quem chama.
- **Portas presas em `127.0.0.1`** no Compose: o banco local não fica exposto na rede.
- **Container sem root** e imagem final só com o JRE.
- **Segredos por variável de ambiente**; `.env` fica fora do Git.

## Decisões da etapa 2

- **Argon2id** com os parâmetros mínimos da OWASP (19 MiB, 2 iterações). O custo de memória torna caro testar senhas em massa com GPU se os hashes vazarem.
- **Access token curto (15 min) e sem estado**: qualquer réplica valida sozinha, sem consultar o banco. Ele leva só o id do usuário, porque o conteúdo de um JWT é legível por qualquer um.
- **Refresh token opaco, rotativo e guardado só como hash SHA-256**. Cada um vale uma vez; se um token já usado aparecer de novo, todas as sessões do usuário são revogadas (detecção de roubo).
- **Revogação atômica** com um único `UPDATE ... WHERE revoked_at IS NULL`: duas requisições simultâneas com o mesmo token não passam as duas.
- **Login não revela quem tem conta**: mesma resposta para e-mail inexistente e senha errada, e o Argon2 roda nos dois casos para o tempo de resposta não denunciar.
- **Rate limit no Redis**, compartilhado entre réplicas: 20 tentativas por IP e 5 falhas por conta a cada 15 minutos, com `429` e `Retry-After`. Se o Redis cair, o login segue sem limite e o erro vai para o log (escolha de disponibilidade).
- **Nenhuma transação aberta durante o hash**: o Argon2 leva dezenas de milissegundos e não pode prender uma conexão do pool.
- **Limite de tamanho em todos os campos**, inclusive senha, para ninguém fazer o servidor calcular o hash de 10 MB de texto.
- **Negar por padrão**: toda rota exige token, exceto as que foram liberadas explicitamente.
- **Cadastro responde `409` para e-mail repetido**. Isso revela que o e-mail existe; a alternativa mais segura é confirmar por e-mail, que fica para quando houver envio de e-mails.
