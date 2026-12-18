# API de documentos com IA

API que recebe PDFs, processa cada um em segundo plano e devolve resumo, classificação e busca semântica sobre o conteúdo. É um projeto de portfólio feito em etapas, com foco em **escala** (muitos usuários ao mesmo tempo) e **segurança** (os dados de cada usuário só são vistos por ele).

## Stack

- Java 21 e Spring Boot 4
- PostgreSQL 17 com pgvector (dados e embeddings)
- Flyway (migrations) e HikariCP (pool de conexões)
- Testcontainers (testes contra um Postgres de verdade)
- Próximas etapas: Spring Security, RabbitMQ, Redis, storage S3/MinIO

## Como rodar

Pré-requisitos: Docker e Java 21.

```bash
cp .env.example .env        # ajuste a senha
docker compose up -d --build
curl localhost:8080/health  # {"status":"UP", ...}
```

Para rodar só o banco e a API pela IDE:

```bash
docker compose up -d postgres
./mvnw spring-boot:run
```

Testes (precisa do Docker rodando):

```bash
./mvnw verify
```

## Endpoints disponíveis

| Rota | Para que serve |
| --- | --- |
| `GET /health` | A API está de pé |
| `GET /health/liveness` | O processo está vivo (o orquestrador reinicia se falhar) |
| `GET /health/readiness` | A réplica pode receber tráfego (inclui o banco) |

## Roteiro

- [x] 1. Base: Spring Boot, Docker Compose, CI, migrations e health checks
- [ ] 2. Autenticação: cadastro, login, JWT, Argon2id, rate limit no login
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
