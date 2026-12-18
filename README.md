# API de documentos com IA

API que recebe PDFs, processa cada um em segundo plano e devolve resumo, classificação e busca semântica sobre o conteúdo. É um projeto de portfólio feito em etapas, com foco em **escala** (muitos usuários ao mesmo tempo) e **segurança** (os dados de cada usuário só são vistos por ele).

## Stack

- Java 21 e Spring Boot 4
- PostgreSQL 17 com pgvector (dados e embeddings)
- Flyway (migrations) e HikariCP (pool de conexões)
- Spring Security com JWT e senhas em Argon2id
- Redis (rate limit; depois, cache)
- RabbitMQ (fila de processamento, com dead letter queue) e PDFBox nos workers
- Storage compatível com S3 (SeaweedFS local; S3 ou R2 em produção) via AWS SDK
- Testcontainers (testes contra Postgres e Redis de verdade)
- Front: React 19, Vite e TypeScript, servido por nginx
- Próximas etapas: extração de texto e IA

## Como rodar

Pré-requisitos: Docker e Java 21.

```bash
cp .env.example .env        # ajuste a senha e gere o JWT_SECRET
docker compose up -d --build
```

Abra http://localhost:3000 para usar o front. O painel do RabbitMQ fica em http://localhost:15672 (usuário e senha do `.env`), e dá para ver a fila enchendo e esvaziando. Para processar com mais workers: `docker compose up -d --scale worker=3`. A API responde direto em http://localhost:8080 (`curl localhost:8080/health`).

Para rodar só o banco e a API pela IDE:

```bash
docker compose up -d postgres redis storage rabbitmq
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
| `POST /v1/documents` | Envia um PDF (multipart, campo `file`, até 20 MB). `202` se novo (vai para a fila), `200` se você já tinha enviado o mesmo arquivo |
| `GET /v1/documents?cursor=&limit=` | Lista os seus documentos, do mais novo ao mais antigo, paginado por cursor |
| `GET /v1/documents/{id}` | Metadados e status de um documento seu |
| `GET /v1/documents/{id}/file` | Baixa o PDF original |
| `DELETE /v1/documents/{id}` | Apaga o registro e o arquivo |
| `GET /health` | A API está de pé |
| `GET /health/liveness` | O processo está vivo (o orquestrador reinicia se falhar) |
| `GET /health/readiness` | A réplica pode receber tráfego (inclui o banco) |

## Front-end

Fica em `web/`. Tem cadastro, login, envio de PDF (arrastando ou escolhendo), lista com status, download e exclusão. A busca entra junto com a etapa de busca semântica.

- **Tokens fora do alcance de scripts**: o access token fica só na memória e o refresh token num cookie `HttpOnly`, `Secure`, `SameSite=Strict`. Nada vai para o `localStorage`, que qualquer script injetado (XSS) conseguiria ler.
- **Sessão sobrevive ao recarregar**: ao abrir a página, o front chama `/v1/auth/refresh` e o cookie devolve um access token novo.
- **Renovação automática e sem corrida**: quando a API responde 401, o front renova o token uma vez e repete a chamada. Várias renovações simultâneas viram uma única chamada, porque cada refresh token vale uma vez só e um segundo uso derruba todas as sessões.
- **Mesma origem**: o nginx serve o front e repassa `/v1` para a API (no desenvolvimento, quem faz isso é o Vite). Não há CORS para configurar e o cookie funciona.
- **Cabeçalhos de segurança no nginx**: Content-Security-Policy restrita à própria origem, `nosniff`, `no-referrer` e bloqueio de iframe.
- **IP real do cliente**: o nginx substitui o `X-Forwarded-For` pelo IP que chegou nele, e a API só confia nesse cabeçalho porque está atrás do nginx. Sem isso, todos os usuários teriam o IP do nginx e o rate limit por IP bloquearia todo mundo junto.

## Roteiro

- [x] 1. Base: Spring Boot, Docker Compose, CI, migrations e health checks
- [x] 2. Autenticação: cadastro, login, JWT, Argon2id, rate limit no login
- [x] 3. Upload com dono: validação, storage, Row Level Security, testes de IDOR
- [x] 4. Fila e workers: RabbitMQ, retries, idempotência, dead letter queue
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

## Decisões da etapa 3

- **Duas camadas contra IDOR** (trocar o id na URL para ver o documento de outra pessoa):
  1. Na aplicação, toda consulta filtra pelo dono, que vem sempre do token, nunca da URL.
  2. No banco, Row Level Security. Em cada transação a API assume o papel restrito `documentos_app` e grava o id do usuário em `app.user_id`. Mesmo uma query que esqueça o `WHERE owner_id`, ou um `INSERT` em nome de outro usuário, é barrada pelo Postgres. Há testes que simulam exatamente esse bug.
- **`SET LOCAL`, não `SET`**: com pool de conexões, um `SET` comum ficaria grudado na conexão, e a próxima requisição herdaria o usuário anterior. O `LOCAL` some no fim da transação.
- **`404` para documento de outra pessoa**, igual a um id que não existe. Um `403` confirmaria que o documento existe.
- **Tipo verificado pelo conteúdo**: os primeiros bytes precisam ser `%PDF-`. Nome e `Content-Type` vêm do cliente e podem mentir.
- **Limite de tamanho em três lugares**: nginx (25 MB), servidor de aplicação (20 MB) e o próprio serviço. Se uma camada for mal configurada, as outras seguram.
- **Upload grava em disco temporário** acima de 1 MB, em vez de manter 20 MB na memória por upload simultâneo.
- **Nada de rede lenta com transação aberta**: o envio para o storage acontece entre transações curtas, para não prender conexões do pool durante segundos.
- **Compensação em vez de transação distribuída**: banco e storage não compartilham transação. Se o banco falha depois do upload, o arquivo é apagado. Ao excluir, o banco vai primeiro, e um arquivo que sobrar no storage é só lixo a limpar, nunca um registro apontando para o nada.
- **Nome original é só metadado**: no storage o arquivo se chama `documents/<uuid>.pdf`, então um nome como `../../etc/passwd` não vira caminho.
- **Deduplicação por SHA-256 por usuário**: reenviar o mesmo arquivo devolve o documento existente, sem gastar storage nem (depois) processamento de IA. Usuários diferentes nunca compartilham documento.
- **Paginação por cursor** `(created_at, id)` com índice: a página 1.000 custa o mesmo que a primeira, ao contrário de `OFFSET`.
- **Download passa pela API** com `Content-Disposition: attachment`, para o navegador baixar em vez de abrir o arquivo dentro do site. Em escala maior, troca-se por URLs assinadas do storage, válidas por poucos minutos.
- **SeaweedFS no lugar do MinIO**: o MinIO deixou de publicar imagens Docker abertas. Como o código fala S3, trocar de storage é só mudar as variáveis `S3_*`.

## Decisões da etapa 4

- **A API não processa nada**: o upload responde `202 Accepted` em milissegundos e o PDF vai para a fila. Mil uploads no mesmo minuto deixam a fila maior, não a API mais lenta. Os workers processam no ritmo que aguentam (backpressure).
- **API e worker são a mesma imagem com papéis diferentes** (`WORKER_ENABLED`). No Compose, a API não consome a fila e o worker escala sozinho: `--scale worker=3`.
- **Padrão outbox**: o documento e a mensagem para a fila são gravados no Postgres na mesma transação. Um relay publica a outbox no RabbitMQ e só marca como enviada depois da confirmação do broker. Teste feito: com o RabbitMQ desligado, o upload continua funcionando; quando ele volta, o documento é processado sozinho.
- **`FOR UPDATE SKIP LOCKED` no relay**: várias réplicas podem rodar o relay sem publicar a mesma mensagem duas vezes nem ficar esperando uma pela outra.
- **Entrega "pelo menos uma vez" + worker idempotente**: toda fila pode entregar uma mensagem repetida. O worker só processa se conseguir mudar o status para `processing` com um `UPDATE` condicional; a mensagem repetida de um documento pronto ou apagado é ignorada.
- **Dois tipos de erro**: PDF corrompido ou com senha é erro permanente, então falha na hora, sem novas tentativas. Erro temporário (storage fora do ar, por exemplo) tenta de novo em 1 s, 3 s e 9 s; esgotadas as tentativas, a mensagem vai para a dead letter queue e o documento fica como `failed`, com uma mensagem para o usuário.
- **`prefetch: 1`**: cada thread de worker recebe uma mensagem por vez, então um worker ocupado não acumula trabalho que outro, livre, poderia fazer.
- **Filas quorum e mensagens persistentes**: sobrevivem a reinícios do RabbitMQ e já estão prontas para um cluster.
- **A mensagem leva só ids**, nunca o PDF. O arquivo continua protegido no storage.
- **PDF lido de um arquivo temporário**, não da memória, com limite de páginas. Vários workers em paralelo não estouram a RAM.
- **Front consulta o status a cada 2 s** só enquanto houver documento na fila. Com muitos usuários, o próximo passo seria o servidor avisar (Server-Sent Events) em vez de cada navegador perguntar.
