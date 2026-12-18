package dev.paiva.docs.search;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import dev.paiva.docs.document.OwnerScope;

/**
 * Busca híbrida: significado (vetores) + palavras (full-text em português).
 *
 * Por que as duas? A semântica acha "locação" quando você busca "aluguel", mas erra
 * com nomes próprios, números e siglas ("CNPJ 12.345", "IPCA"). A busca por palavras é
 * o contrário. Cada uma gera um ranking e juntamos com Reciprocal Rank Fusion (RRF):
 * score = soma de 1/(60 + posição) em cada ranking. Não precisa calibrar escalas
 * diferentes (distância de cosseno x relevância textual), só as posições importam.
 */
@Service
public class SearchService {

    /** Candidatos de cada ranking antes da fusão. */
    static final int CANDIDATES = 40;
    /** Constante padrão do RRF: suaviza o peso das primeiras posições. */
    static final int RRF_K = 60;

    public record Hit(UUID documentId, String filename, String category, String snippet, double score) {
    }

    private final JdbcTemplate jdbc;
    private final OwnerScope scope;
    private final EmbeddingProvider embeddings;
    private final String sql;

    SearchService(JdbcTemplate jdbc, OwnerScope scope, EmbeddingProvider embeddings) {
        this.jdbc = jdbc;
        this.scope = scope;
        this.embeddings = embeddings;
        this.sql = buildSql(embeddings.model(), embeddings.dimensions());
    }

    public List<Hit> search(UUID ownerId, String query, int limit) {
        // O embedding da pergunta é calculado FORA da transação: não segura conexão do
        // pool enquanto o modelo trabalha.
        String vector = Vectors.literal(embeddings.embedQuery(query));
        return scope.run(ownerId, () -> {
            // O índice HNSW devolve os vizinhos mais próximos de TODOS os usuários, e só
            // depois o RLS filtra os do dono. Com muitos usuários, os 40 primeiros podem
            // ser todos de outras pessoas e a busca voltaria vazia. A busca iterativa
            // (pgvector 0.8+) continua andando no índice até achar linhas suficientes
            // que passem no filtro.
            jdbc.execute("SET LOCAL hnsw.iterative_scan = relaxed_order");
            return jdbc.query(sql, (rs, i) -> new Hit(rs.getObject("document_id", UUID.class),
                    rs.getString("filename"), rs.getString("category"), rs.getString("content"),
                    rs.getDouble("score")), vector, vector, query, limit);
        });
    }

    /**
     * Modelo e dimensão entram como literais, não como parâmetros: o índice HNSW é
     * parcial (WHERE embedding_model = '...') e por expressão (::vector(384)), e o
     * planner só usa o índice se a consulta tiver exatamente o mesmo texto. Os dois
     * valores vêm do código, nunca do usuário, então não há risco de SQL injection.
     */
    static String buildSql(String model, int dims) {
        if (!model.matches("[a-z0-9.-]+")) {
            throw new IllegalArgumentException("Nome de modelo inválido: " + model);
        }
        String vec = "embedding::vector(" + dims + ")";
        String param = "cast(? as vector(" + dims + "))";
        return """
                with sem_candidates as (
                    select id, %1$s <=> %2$s as distance
                    from document_chunks
                    where embedding_model = '%3$s'
                    order by %1$s <=> %2$s
                    limit %4$d
                ), sem as (
                    select id, row_number() over (order by distance) as r from sem_candidates
                ), kw_candidates as (
                    select id, ts_rank_cd(tsv, q) as rank
                    from document_chunks, websearch_to_tsquery('portuguese', ?) q
                    where tsv @@ q
                    order by rank desc
                    limit %4$d
                ), kw as (
                    select id, row_number() over (order by rank desc) as r from kw_candidates
                ), fused as (
                    select id, sum(1.0 / (%5$d + r)) as score
                    from (select * from sem union all select * from kw) u
                    group by id
                ), best as (
                    -- O melhor trecho de cada documento: o resultado é por documento.
                    select distinct on (c.document_id) c.document_id, c.content, f.score
                    from fused f join document_chunks c on c.id = f.id
                    order by c.document_id, f.score desc
                )
                select b.document_id, d.filename, d.category, b.content, b.score
                from best b join documents d on d.id = b.document_id
                order by b.score desc
                limit ?
                """.formatted(vec, param, model, CANDIDATES, RRF_K);
    }
}
