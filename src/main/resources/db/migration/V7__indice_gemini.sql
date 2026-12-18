-- Índice HNSW para os vetores do Gemini (768 dimensões). Mesmo padrão da V6: parcial
-- por modelo e por expressão com a dimensão do modelo.
CREATE INDEX document_chunks_hnsw_gemini_idx ON document_chunks
    USING hnsw ((embedding::vector(768)) vector_cosine_ops)
    WHERE embedding_model = 'gemini-embedding-001';
