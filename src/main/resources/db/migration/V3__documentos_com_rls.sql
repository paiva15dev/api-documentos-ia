-- Documentos enviados. O PDF fica no storage de objetos; aqui só os metadados.
CREATE TABLE documents (
    id          UUID PRIMARY KEY,
    owner_id    UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    filename    VARCHAR(255) NOT NULL,
    storage_key VARCHAR(255) NOT NULL,
    sha256      VARCHAR(64)  NOT NULL,
    size_bytes  BIGINT       NOT NULL,
    status      VARCHAR(20)  NOT NULL DEFAULT 'pending'
                CHECK (status IN ('pending', 'processing', 'done', 'failed')),
    error       VARCHAR(500),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- Listar os documentos de um usuário, do mais novo para o mais antigo, com paginação
-- por cursor (created_at, id). O id desempata dois uploads no mesmo instante.
CREATE INDEX documents_owner_created ON documents (owner_id, created_at DESC, id DESC);

-- O mesmo usuário enviando o mesmo arquivo de novo reaproveita o documento existente.
CREATE UNIQUE INDEX documents_owner_sha256 ON documents (owner_id, sha256);

-- ---------------------------------------------------------------------------
-- Row Level Security: a segunda camada de proteção.
--
-- A aplicação já filtra tudo por dono. Mas se algum dia um bug esquecer o filtro,
-- o próprio banco não devolve linhas de outro usuário.
--
-- Como funciona: em cada transação, a API troca para o papel "documentos_app"
-- (sem privilégios de superusuário, então as políticas valem para ele) e grava o
-- id do usuário logado em "app.user_id". Ambos com escopo LOCAL, ou seja, somem no
-- fim da transação. Isso é essencial com pool de conexões: a próxima requisição
-- que pegar essa conexão não herda o usuário da anterior.
-- ---------------------------------------------------------------------------
DO $$
BEGIN
    IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'documentos_app') THEN
        CREATE ROLE documentos_app NOLOGIN;
    END IF;
END
$$;

-- Permite que o usuário de conexão da API assuma o papel restrito.
GRANT documentos_app TO CURRENT_USER;
GRANT USAGE ON SCHEMA public TO documentos_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON documents TO documentos_app;

ALTER TABLE documents ENABLE ROW LEVEL SECURITY;
-- Vale até para o dono da tabela.
ALTER TABLE documents FORCE ROW LEVEL SECURITY;

-- Sem app.user_id definido, current_setting(..., true) devolve NULL e a comparação
-- nunca é verdadeira: nenhuma linha aparece. Negar por padrão.
CREATE POLICY documents_owner ON documents
    USING (owner_id = nullif(current_setting('app.user_id', true), '')::uuid)
    WITH CHECK (owner_id = nullif(current_setting('app.user_id', true), '')::uuid);
