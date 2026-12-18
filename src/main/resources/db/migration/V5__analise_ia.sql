-- Resultado da análise por IA (etapa 5).
--
-- Guardamos só o resultado (resumo, categoria, tags), não o texto extraído do PDF:
-- menos cópias do conteúdo do usuário espalhadas = menos coisa para proteger e apagar.
-- O texto pode ser extraído de novo do arquivo original quando precisarmos (etapa 6).
ALTER TABLE documents
    ADD COLUMN summary  TEXT,
    ADD COLUMN category VARCHAR(32),
    ADD COLUMN tags     TEXT[] NOT NULL DEFAULT '{}',
    -- Qual modelo gerou a análise: útil para auditar e para reprocessar quando trocar de modelo.
    ADD COLUMN ai_model VARCHAR(64);

-- Listar/filtrar por categoria dentro dos documentos de um usuário.
CREATE INDEX documents_owner_category_idx ON documents (owner_id, category);
