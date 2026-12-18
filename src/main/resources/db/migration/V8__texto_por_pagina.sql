-- ---------------------------------------------------------------------------
-- Busca dentro de um PDF ("Ctrl+F" com número de página).
--
-- Os trechos da V6 servem para achar QUAL documento fala de algo, mas não sabem a
-- página e se sobrepõem (contariam a mesma palavra duas vezes). Aqui fica o texto de
-- cada página, uma linha por página:
--   - content: o texto como saiu do PDF, para montar o trecho mostrado ao usuário;
--   - folded: o mesmo texto em minúsculas e sem acentos, com O MESMO tamanho, para a
--     busca ignorar maiúsculas e acentos e a posição achada valer nos dois.
-- ---------------------------------------------------------------------------
CREATE TABLE document_pages (
    -- ON DELETE CASCADE: apagar o documento apaga o texto das páginas junto.
    document_id UUID NOT NULL REFERENCES documents (id) ON DELETE CASCADE,
    owner_id    UUID NOT NULL,
    page        INT  NOT NULL,
    content     TEXT NOT NULL,
    folded      TEXT NOT NULL,
    PRIMARY KEY (document_id, page)
);

GRANT SELECT, INSERT, UPDATE, DELETE ON document_pages TO documentos_app;

ALTER TABLE document_pages ENABLE ROW LEVEL SECURITY;
ALTER TABLE document_pages FORCE ROW LEVEL SECURITY;

CREATE POLICY document_pages_owner ON document_pages
    USING (owner_id = nullif(current_setting('app.user_id', true), '')::uuid)
    WITH CHECK (owner_id = nullif(current_setting('app.user_id', true), '')::uuid);
