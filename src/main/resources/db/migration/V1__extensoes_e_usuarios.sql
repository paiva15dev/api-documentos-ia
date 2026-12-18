-- pgvector: tipo "vector" e índices de similaridade para a busca semântica.
CREATE EXTENSION IF NOT EXISTS vector;

-- Usuários. Guardamos o mínimo necessário (LGPD: minimização).
-- A senha nunca é guardada, só o hash Argon2id (etapa 2).
CREATE TABLE users (
    id            UUID PRIMARY KEY,
    email         VARCHAR(320) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- E-mail único sem diferenciar maiúsculas e minúsculas.
CREATE UNIQUE INDEX users_email_unique ON users (lower(email));
