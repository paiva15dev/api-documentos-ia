-- Resultado do processamento.
ALTER TABLE documents
    ADD COLUMN pages        INT,
    ADD COLUMN attempts     INT NOT NULL DEFAULT 0,
    ADD COLUMN processed_at TIMESTAMPTZ;

-- ---------------------------------------------------------------------------
-- Transactional outbox.
--
-- Problema: ao receber um upload, precisamos (1) gravar o documento no banco e
-- (2) publicar uma mensagem na fila. São dois sistemas diferentes, sem transação
-- em comum. Se a API cair entre um e outro, ou o documento existe sem mensagem
-- (fica "Na fila" para sempre) ou a mensagem existe sem documento.
--
-- Solução: a mensagem também vai para o banco, nesta tabela, NA MESMA TRANSAÇÃO do
-- documento. Ou os dois são gravados, ou nenhum. Um processo separado (o relay) lê
-- as mensagens pendentes daqui, publica no RabbitMQ e marca como enviadas.
-- ---------------------------------------------------------------------------
CREATE TABLE outbox (
    id           BIGSERIAL PRIMARY KEY,
    topic        VARCHAR(100) NOT NULL,
    payload      JSONB        NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    sent_at      TIMESTAMPTZ
);

-- O relay só procura mensagens não enviadas; o índice parcial fica pequeno.
CREATE INDEX outbox_pending ON outbox (id) WHERE sent_at IS NULL;

-- O papel restrito da API só pode ACRESCENTAR mensagens, nunca ler as de outros
-- usuários. Quem lê é o relay, que roda com o usuário de conexão normal.
GRANT INSERT ON outbox TO documentos_app;
GRANT USAGE ON SEQUENCE outbox_id_seq TO documentos_app;
