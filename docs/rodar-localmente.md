# Como rodar localmente (Windows)

Este guia sobe o projeto inteiro na sua máquina: banco, fila, storage, API, worker e front. Os comandos são para o **PowerShell**. No macOS ou Linux, os passos são os mesmos; onde o comando muda, há uma nota.

Tempo estimado: 10 minutos do seu lado, mais 5 a 15 minutos de downloads na primeira vez.

---

## 1. Instale o que precisa

| Programa | Para quê | Onde baixar |
| --- | --- | --- |
| Git | clonar o repositório | https://git-scm.com/download/win |
| Docker Desktop | rodar todos os serviços | https://www.docker.com/products/docker-desktop |

No Docker Desktop:

1. Na instalação, deixe marcada a opção **Use WSL 2**. Se o Windows pedir para instalar ou atualizar o WSL, aceite e reinicie.
2. Abra o Docker Desktop e espere o ícone da baleia ficar verde ("Engine running").
3. Em **Settings > Resources**, deixe pelo menos **4 GB de memória** para o Docker. São 7 containers, dois deles com Java.

Confira no PowerShell:

```powershell
git --version
docker --version
docker compose version
```

Os três precisam responder com um número de versão.

> Java e Node **não** são necessários para rodar com Docker. Eles só entram no passo 9 (desenvolver pela IDE).

## 2. Clone o repositório

```powershell
cd $HOME
git clone https://github.com/paiva15dev/api-documentos-ia.git
cd api-documentos-ia
```

## 3. Crie o arquivo `.env`

O `.env` guarda senhas e chaves. Ele nunca vai para o Git (está no `.gitignore`).

O jeito mais fácil é o script, que copia o modelo e já gera a chave dos tokens e senhas aleatórias:

```powershell
powershell -ExecutionPolicy Bypass -File scripts\gerar-env.ps1
```

> macOS/Linux: `./scripts/gerar-env.sh`

Ele não sobrescreve um `.env` que já existe. Para conferir que a chave foi gerada:

```powershell
Select-String '^(JWT_SECRET|DB_PASSWORD)=' .env
```

> **Cuidado ao editar o `.env`:** troque só os valores, sem apagar as outras linhas. Sem `JWT_SECRET`, a API se recusa a subir (de propósito, para não assinar logins com uma chave vazia).

No fim do `.env` ficam as **portas** que o projeto usa na sua máquina (`POSTGRES_HOST_PORT=5432`, `WEB_HOST_PORT=3000`...). Se alguma já estiver em uso por outro programa, troque por uma livre, por exemplo `POSTGRES_HOST_PORT=15432`. Se trocar `WEB_HOST_PORT` ou `API_HOST_PORT`, use a porta nova nos endereços deste guia.

Deixe `AI_PROVIDER=fake` e `EMBEDDINGS_PROVIDER=local` por enquanto. Assim tudo funciona sem nenhuma chave paga. O passo 7 mostra como ligar o Claude e a Voyage.

> **Importante:** a senha do banco é gravada na primeira vez que o Postgres sobe. Se você trocar `DB_PASSWORD` depois, veja "A API não conecta no banco" em Problemas comuns.

## 4. Suba tudo

```powershell
docker compose up -d --build
```

Na primeira vez, o Docker baixa as imagens e compila a API e o front. Isso leva alguns minutos. Nas próximas vezes, é rápido.

Confira se tudo subiu:

```powershell
docker compose ps
```

Todos os serviços devem aparecer como `running` ou `healthy`. A API leva uns 20 a 40 segundos para ficar pronta depois que o container sobe. Teste:

```powershell
curl.exe http://localhost:8080/health
```

A resposta esperada é `{"status":"UP"}`.

> No PowerShell, use `curl.exe` e não só `curl`, que é um apelido para outro comando.

## 5. Use o sistema

Abra **http://localhost:3000** no navegador e siga este roteiro:

1. **Criar conta**: e-mail qualquer e senha com 12 caracteres ou mais.
2. **Entrar** com a conta criada.
3. **Enviar um PDF** em "Meus documentos". O status passa de "Na fila" para "Processando" e depois "Pronto" sozinho, sem recarregar a página.
4. Veja o **resumo, a categoria e as tags** embaixo do arquivo. Com `AI_PROVIDER=fake`, o resumo é só o começo do texto e aparece "gerado por fake".
5. **Buscar** em "Busca" por uma palavra ou frase do documento.
6. Experimente o isolamento: saia, crie outra conta e confira que ela não vê nem encontra os documentos da primeira.

## 6. Ferramentas para observar

| O que | Onde |
| --- | --- |
| Painel do RabbitMQ (filas, mensagens, dead letter queue) | http://localhost:15672 (usuário e senha `RABBITMQ_*` do `.env`) |
| Logs do worker (processamento dos PDFs) | `docker compose logs -f worker` |
| Logs da API | `docker compose logs -f api` |
| Banco de dados (psql) | `docker compose exec postgres psql -U documentos -d documentos` |
| Mais workers em paralelo | `docker compose up -d --scale worker=3` |

Um experimento que mostra a fila funcionando: pare o RabbitMQ com `docker compose stop rabbitmq`, envie um PDF (ele fica "Na fila"), suba de novo com `docker compose start rabbitmq` e veja o documento ser processado sozinho.

## 7. Ligar a IA de verdade

Com `AI_PROVIDER=fake`, o "resumo" é só o começo do texto (aparece "prévia sem IA" na tela). Para ver a IA resumindo e classificando, escolha uma das opções abaixo.

### Opção grátis: Gemini (para testar)

1. Entre em https://aistudio.google.com com uma conta Google e clique em **Get API key** > **Create API key**.
2. No `.env`:
   ```bash
   AI_PROVIDER=gemini
   EMBEDDINGS_PROVIDER=gemini
   GEMINI_API_KEY=AIza...
   ```
3. `docker compose up -d --build` e envie um PDF novo.

Assim o resumo, a categoria e a busca pelo significado (em português) passam a funcionar, sem custo, dentro da cota gratuita do Google. Se a cota por minuto estourar, o worker espera e tenta de novo sozinho.

> **Privacidade:** no plano gratuito, o Google pode usar o conteúdo enviado para melhorar os produtos dele. Use só PDFs de teste, nada pessoal ou sigiloso. Para dados reais, use um plano pago (Claude, Voyage ou Gemini pago), que não usa os dados para treino.

### Opção paga: Claude e Voyage

Edite o `.env`:

```bash
# Resumo e classificação com o Claude
AI_PROVIDER=claude
ANTHROPIC_API_KEY=sk-ant-...      # crie em https://console.anthropic.com

# Busca semântica melhor em português
EMBEDDINGS_PROVIDER=voyage
VOYAGE_API_KEY=pa-...             # crie em https://dash.voyageai.com
```

Depois recrie os containers para pegarem as variáveis novas:

```powershell
docker compose up -d
```

Cada documento analisado consome créditos dessas contas. Os documentos enviados antes da troca não são reanalisados sozinhos; envie um PDF novo para ver o resultado.

## 8. Parar

```powershell
docker compose down        # para tudo e MANTÉM os dados
docker compose down -v     # para tudo e APAGA banco, arquivos e filas
```

## 9. Desenvolver pela IDE (opcional)

Para mexer no código e ver o resultado sem recompilar imagens, rode só a infraestrutura no Docker e a API e o front direto na máquina.

Instale também:

- **JDK 21** (Temurin): https://adoptium.net
- **Node.js 22**: https://nodejs.org

Suba só a infraestrutura:

```powershell
docker compose up -d postgres redis rabbitmq storage
```

Carregue o `.env` no terminal (vale só para esta janela do PowerShell) e rode a API:

```powershell
Get-Content .env | Where-Object { $_ -match '^[A-Z_]+=' } | ForEach-Object {
  $k, $v = $_ -split '=', 2
  Set-Item "env:$k" $v
}
.\mvnw.cmd spring-boot:run
```

> macOS/Linux: `set -a; source .env; set +a; ./mvnw spring-boot:run`

Nesse modo, a mesma instância faz o papel da API e do worker. Em outro terminal, rode o front:

```powershell
cd web
npm install
npm run dev
```

Abra **http://localhost:5173**. O Vite repassa as chamadas `/v1` para a API em `localhost:8080`.

Testes (o Docker precisa estar rodando, porque os testes sobem Postgres, Redis, RabbitMQ e storage de verdade):

```powershell
.\mvnw.cmd verify
cd web; npm test
```

---

## Problemas comuns

**`ports are not available`, `port is already allocated`, `address already in use` ou `forbidden by its access permissions`**
A porta já está em uso por outro programa (comum: um Postgres instalado no Windows na 5432), ou o Windows reservou essa faixa de portas (acontece com Hyper-V e WSL). Troque a porta no `.env`, por exemplo `POSTGRES_HOST_PORT=15432`, e rode `docker compose up -d` de novo. Não precisa recompilar.

Para ver quem usa a porta: `netstat -ano | findstr :5432`. Para ver as faixas reservadas pelo Windows: `netsh interface ipv4 show excludedportrange protocol=tcp`.

**A API não sobe e o log fala em `JWT_SECRET`**
Veja com `docker compose logs api`. A chave está vazia ou curta demais. Gere de novo (passo 3) e confira que ficou numa linha só, sem espaços. Depois rode `docker compose up -d`.

**A API não conecta no banco (`password authentication failed`)**
A senha do banco foi gravada na primeira subida, e o `.env` mudou depois. Se não tem dados importantes, apague o volume e suba de novo:
`docker compose down -v` e depois `docker compose up -d --build`.

**O build falha com `/bin/sh^M` ou `bad interpreter`**
É fim de linha do Windows (CRLF) num script Linux. O repositório já evita isso com `.gitattributes`. Se você clonou antes dessa correção, atualize e normalize o clone (descarta alterações locais não commitadas; o `.env` não é afetado):
`git pull`, depois `git rm --cached -r .` e `git reset --hard`.

**O Windows mostra "Vmmem" ou "Hyper-V Host Compute Service" usando muitos GB de RAM**
É a máquina virtual do WSL 2, onde o Docker roda. Ela cresce com o uso (builds, cache de disco do Linux) e devolve memória ao Windows devagar. Três coisas resolvem:

1. Cada container já tem um teto de memória no `compose.yaml` (somados, ~3,3 GB).
2. Limite a VM inteira criando o arquivo `%UserProfile%\.wslconfig` (`notepad $env:USERPROFILE\.wslconfig`) com:
   ```ini
   [wsl2]
   memory=6GB

   [experimental]
   autoMemoryReclaim=gradual
   ```
   O `autoMemoryReclaim` faz a VM devolver aos poucos a memória que não usa mais.
3. Aplique fechando tudo e reiniciando o WSL: `docker compose down`, `wsl --shutdown`, e abra o Docker Desktop de novo.

Para ver quanto cada container usa: `docker stats --no-stream`.

**Containers reiniciando sem parar, ou o PC muito lento**
Falta memória para o Docker. Aumente em **Settings > Resources** (passo 1) ou o `memory` do `.wslconfig`, ou rode um worker só.

**O documento fica "Na fila" para sempre**
Veja se o worker está de pé (`docker compose ps`) e o log dele (`docker compose logs worker`). No painel do RabbitMQ, a fila `documents.process` mostra se há mensagens paradas.

**`localhost:3000` não abre**
Confira se o container `web` está rodando com `docker compose ps`. Se você acabou de subir, espere a API ficar pronta (passo 4).
