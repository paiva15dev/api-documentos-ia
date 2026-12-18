-- ---------------------------------------------------------------------------
-- Busca semântica (etapa 6).
--
-- Cada documento é dividido em trechos ("chunks") de ~1.000 caracteres. Cada trecho
-- tem dois índices de busca:
--   - embedding: vetor que representa o SIGNIFICADO do texto (busca semântica);
--   - tsv: palavras normalizadas em português (busca por palavras, full-text).
-- A busca combina as duas (busca híbrida).
-- ---------------------------------------------------------------------------
CREATE TABLE document_chunks (
    id              BIGSERIAL PRIMARY KEY,
    -- ON DELETE CASCADE: apagar o documento apaga os trechos. Importante para LGPD:
    -- o texto do usuário não pode sobrar em nenhum canto depois da exclusão.
    document_id     UUID        NOT NULL REFERENCES documents (id) ON DELETE CASCADE,
    owner_id        UUID        NOT NULL,
    chunk_index     INT         NOT NULL,
    content         TEXT        NOT NULL,
    -- Coluna gerada: o Postgres mantém o tsvector em dia sozinho.
    tsv             TSVECTOR    GENERATED ALWAYS AS (to_tsvector('portuguese', content)) STORED,
    -- Sem dimensão fixa: cada modelo de embedding tem a sua (384 no local, 1024 na
    -- Voyage). A coluna embedding_model diz qual modelo gerou o vetor; vetores de
    -- modelos diferentes não são comparáveis entre si.
    embedding       vector      NOT NULL,
    embedding_model VARCHAR(64) NOT NULL,
    UNIQUE (document_id, chunk_index)
);

CREATE INDEX document_chunks_document_idx ON document_chunks (document_id);
CREATE INDEX document_chunks_tsv_idx ON document_chunks USING gin (tsv);

-- HNSW: índice aproximado de vizinhos mais próximos. Sem ele, cada busca compara a
-- pergunta com TODOS os vetores (busca exata, lenta com milhões de trechos). Com ele,
-- navega um grafo e visita só uma fração. Troca um pouco de precisão por muita
-- velocidade.
--
-- Como a coluna não tem dimensão fixa, o índice é por expressão (cast para a dimensão
-- do modelo) e parcial (só as linhas daquele modelo). A consulta precisa usar
-- exatamente a mesma expressão e o mesmo WHERE para o Postgres usar o índice.
CREATE INDEX document_chunks_hnsw_local_idx ON document_chunks
    USING hnsw ((embedding::vector(384)) vector_cosine_ops)
    WHERE embedding_model = 'all-minilm-l6-v2-q';

CREATE INDEX document_chunks_hnsw_voyage4_idx ON document_chunks
    USING hnsw ((embedding::vector(1024)) vector_cosine_ops)
    WHERE embedding_model = 'voyage-4';

-- Mesmo isolamento dos documentos: cada usuário só enxerga os próprios trechos.
GRANT SELECT, INSERT, UPDATE, DELETE ON document_chunks TO documentos_app;
GRANT USAGE ON SEQUENCE document_chunks_id_seq TO documentos_app;

ALTER TABLE document_chunks ENABLE ROW LEVEL SECURITY;
ALTER TABLE document_chunks FORCE ROW LEVEL SECURITY;

CREATE POLICY document_chunks_owner ON document_chunks
    USING (owner_id = nullif(current_setting('app.user_id', true), '')::uuid)
    WITH CHECK (owner_id = nullif(current_setting('app.user_id', true), '')::uuid);
