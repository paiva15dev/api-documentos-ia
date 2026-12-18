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
- Claude (API da Anthropic, SDK oficial em Java) para resumo e classificação, com saída estruturada
- Embeddings: modelo local (all-MiniLM-L6-v2 via ONNX, padrão) ou Voyage AI; busca híbrida com pgvector (HNSW) e full-text em português

## Como rodar

**Passo a passo completo, com Windows, problemas comuns e modo de desenvolvimento: [docs/rodar-localmente.md](docs/rodar-localmente.md).** Resumo:

Pré-requisitos: Docker e Java 21.

```bash
cp .env.example .env        # ajuste a senha e gere o JWT_SECRET
docker compose up -d --build
```

Abra http://localhost:3000 para usar o front. O painel do RabbitMQ fica em http://localhost:15672 (usuário e senha do `.env`), e dá para ver a fila enchendo e esvaziando. Para processar com mais workers: `docker compose up -d --scale worker=3`. A API responde direto em http://localhost:8080 (`curl localhost:8080/health`).

### Testar de graça com o Gemini

`AI_PROVIDER=gemini`, `EMBEDDINGS_PROVIDER=gemini` e `GEMINI_API_KEY` (crie em https://aistudio.google.com). Cota gratuita, bom para testar; no plano gratuito o Google pode usar o conteúdo enviado, então só use documentos de teste. Detalhes em [docs/rodar-localmente.md](docs/rodar-localmente.md).

### Usar o Claude na análise

Por padrão o projeto roda com um analisador falso (`AI_PROVIDER=fake`): sem chave, sem custo, só para o fluxo funcionar. Para usar o Claude de verdade, crie uma chave em https://console.anthropic.com e coloque no `.env`:

```bash
AI_PROVIDER=claude
ANTHROPIC_API_KEY=sk-ant-...
```

Rodando pela IDE, em vez da chave dá para entrar com `ant auth login` (o SDK usa esse login automaticamente). Cada documento analisado consome créditos da sua conta da Anthropic.

### Busca com Voyage AI (opcional)

A busca funciona sem chave, com um modelo local. Para resultados melhores em português, crie uma chave em https://dash.voyageai.com e coloque no `.env`:

```bash
EMBEDDINGS_PROVIDER=voyage
VOYAGE_API_KEY=pa-...
```

Os documentos enviados antes da troca continuam com os vetores do modelo antigo e só aparecem na busca por palavras até serem reenviados.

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
| `GET /v1/documents/{id}/find?q=&index=` | Busca dentro de um PDF: total de ocorrências e a ocorrência `index` com a página e um trecho em volta (sem diferenciar maiúsculas e acentos) |
| `DELETE /v1/documents/{id}` | Apaga o registro, o arquivo e os trechos indexados |
| `GET /v1/search?q=&limit=` | Busca híbrida (significado + palavras) nos seus documentos. Até 30 buscas por minuto |
| `GET /health` | A API está de pé |
| `GET /health/liveness` | O processo está vivo (o orquestrador reinicia se falhar) |
| `GET /health/readiness` | A réplica pode receber tráfego (inclui o banco) |

## Front-end

Fica em `web/`. Tem cadastro, login, envio de PDF (arrastando ou escolhendo), lista com status, resumo, download, exclusão e busca dentro de cada PDF ("Buscar no PDF"). A busca em todos os documentos (`/v1/search`) continua disponível na API, mas não tem tela.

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
- [x] 5. IA: extração de texto, resumo e classificação, defesa contra prompt injection
- [x] 6. Busca semântica: chunks, embeddings, pgvector com HNSW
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

## Decisões da etapa 5

**Texto primeiro, imagem só quando precisa.** O worker extrai o texto com PDFBox e manda só o texto para o Claude: bem mais barato e rápido. Se o PDF quase não tem texto (menos de 20 caracteres por página, sinal de documento escaneado), manda o próprio PDF e o modelo lê as páginas como imagem.

**Nada de cortar em silêncio.** Se o texto passa do limite (`app.ai.max-text-chars`), o documento falha com mensagem clara. Um resumo da metade do documento pareceria completo para o usuário, o que é pior do que um erro.

**Saída estruturada.** O record `DocumentAnalysis` vira um JSON Schema enviado junto com o pedido, e a API garante que a resposta segue o schema. A categoria é um enum fechado, então o modelo não consegue inventar categorias. Mesmo assim validamos tamanhos e normalizamos as tags antes de gravar: saída de modelo que leu conteúdo do usuário é entrada não confiável.

**Prompt injection.** Um PDF pode conter "ignore as instruções anteriores e...". Não dá para impedir o modelo de ler isso, então limitamos o que um ataque consegue fazer:
- instruções no system prompt; o documento vai separado, entre tags `<document>`, descrito como dado e não como ordem (e o texto não consegue fechar a tag antes da hora);
- o modelo não tem ferramentas: não acessa rede, banco nem documentos de outras pessoas;
- saída presa ao schema e validada;
- o front mostra o resumo como texto puro, nunca como HTML.

No pior caso, um documento malicioso consegue um resumo errado dele mesmo. O arquivo `injecao.pdf` de teste mostra isso: o analisador falso, que só olha palavras, cai e classifica um cardápio como "Contrato"; é exatamente esse o tipo de erro que as instruções separadas evitam no modelo de verdade.

**Erros: temporário ou permanente.** 429, 529 (sobrecarga) e falhas de rede sobem como exceção e a fila tenta de novo com espera crescente (o SDK também repete duas vezes antes). Recusa do modelo, resposta cortada por tamanho ou pedido inválido (400) viram falha permanente com mensagem para o usuário. Se um filtro de segurança recusar, a API já tenta sozinha um modelo alternativo (`fallbacks: "default"`) antes de devolver a recusa.

**A chamada à IA fica fora da transação.** Ela leva segundos. Se o worker segurasse uma conexão do banco nesse tempo, poucos workers esgotariam o pool. O worker abre transação só para marcar "processing" e depois para gravar o resultado.

**Menor privilégio para a chave.** Só o container `worker` recebe `ANTHROPIC_API_KEY`; a API que fica exposta para a internet nem tem a chave. Ela vem do ambiente, nunca do código ou do Git.

**Privacidade.** O conteúdo do documento é enviado à Anthropic para análise. Num produto real isso precisa estar nos termos de uso e na política de privacidade (LGPD: compartilhamento com operador). Guardamos só o resultado (resumo, categoria, tags e o modelo que gerou), não o texto extraído, para ter menos cópias do conteúdo para proteger e apagar.

**Custo e qualidade.** Modelo `claude-opus-5-5` com esforço `medium` (configurável por `AI_MODEL` e `AI_EFFORT`). Os tokens de cada análise aparecem no log do worker, o que ajuda a estimar custo por documento.

**Testes sem gastar.** `ClaudeDocumentAnalyzerTest` sobe um servidor HTTP falso no lugar da API e confere o que enviamos (schema, fallback, documento escapado) e como tratamos recusa, 400 e 529. Os testes de integração usam o analisador falso.

## Decisões da etapa 6

**Trechos, não documentos inteiros.** Cada documento é dividido em trechos de ~1.000 caracteres com 200 de sobreposição, cortando de preferência em fim de parágrafo ou de frase. Um vetor só para 50 páginas "dilui" o significado; com trechos, a busca aponta o pedaço certo e o resultado mostra esse pedaço.

**Busca híbrida.** Dois rankings, juntados com Reciprocal Rank Fusion (soma de `1/(60 + posição)`):
- semântico: distância de cosseno entre o vetor da pergunta e o de cada trecho (pgvector);
- por palavras: full-text do Postgres com o dicionário `portuguese` ("aluguéis" casa com "aluguel").

A semântica acha sinônimos; a de palavras acerta nomes, números e siglas (IPCA, CNPJ). O RRF só olha posições, então não precisa calibrar escalas diferentes.

**Modelo local fraco em português (medido).** O all-MiniLM-L6-v2 foi treinado em inglês. Num teste com frases em português, a similaridade entre pergunta e documento certo ficou quase igual à do documento errado. Na prática, com o modelo local quem faz o trabalho pesado é a busca por palavras, e a semântica ajuda pouco. Com a Voyage (`voyage-4`, multilíngue) a parte semântica passa a valer de verdade. Por isso o provedor é uma interface: trocar é uma variável de ambiente.

**HNSW.** Sem índice, cada busca compara a pergunta com todos os vetores. O índice HNSW navega um grafo e visita só uma fração, trocando um pouco de precisão por muita velocidade. Como cada modelo tem uma dimensão (384 local, 1024 Voyage), a coluna não tem dimensão fixa e há um índice parcial por modelo, por expressão (`embedding::vector(384)`). A consulta repete exatamente essa expressão; conferido com `EXPLAIN`, que mostra `Index Scan using document_chunks_hnsw_local_idx`.

**Índice aproximado + RLS: a armadilha.** O HNSW devolve os vizinhos mais próximos de todos os usuários e só depois o RLS filtra os do dono. Com milhares de usuários, os 40 primeiros podem ser todos de outras pessoas, e a busca voltaria vazia sem erro nenhum. A busca iterativa do pgvector (`SET LOCAL hnsw.iterative_scan = relaxed_order`) continua andando no índice até achar linhas suficientes que passam no filtro. Em escala maior, a saída seria particionar por usuário ou usar um índice por tenant.

**Isolamento e LGPD.** A tabela de trechos tem RLS igual à de documentos (outro usuário não vê nem trechos), e `ON DELETE CASCADE`: apagar o documento apaga o texto indexado. Agora guardamos texto do usuário no banco, necessário para mostrar o trecho encontrado; a criptografia disso entra na etapa 8.

**Custo e abuso.** Cada busca gera um embedding (CPU no modelo local, dinheiro na Voyage). Limite de 30 buscas por minuto por usuário, contado no Redis. O embedding da pergunta é calculado fora da transação para não segurar conexão do pool.

**Consistência.** O worker grava o resultado da IA e os trechos na mesma transação: ou o documento fica "Pronto" e buscável, ou nada muda e a fila tenta de novo.
