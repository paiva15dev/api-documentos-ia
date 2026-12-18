package dev.paiva.docs.search;

import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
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
    /**
     * Marcadores do destaque no trecho. São caracteres de controle que não aparecem em
     * texto de PDF, então o front sabe exatamente o que destacar sem montar HTML.
     */
    static final String MARK_START = "\u0002";
    static final String MARK_END = "\u0003";

    /** "texto": o trecho contém as palavras buscadas. "significado": só é parecido. */
    public enum MatchType {
        texto, significado
    }

    public record Hit(UUID documentId, String filename, String category, String snippet, MatchType matchType,
            double score) {
    }

    private final JdbcTemplate jdbc;
    private final OwnerScope scope;
    private final EmbeddingProvider embeddings;
    private final double maxDistance;
    private final String sql;

    SearchService(JdbcTemplate jdbc, OwnerScope scope, EmbeddingProvider embeddings,
            @Value("${app.search.min-similarity:#{null}}") Double minSimilarity) {
        this.jdbc = jdbc;
        this.scope = scope;
        this.embeddings = embeddings;
        // Distância de cosseno = 1 - similaridade.
        this.maxDistance = 1 - (minSimilarity != null ? minSimilarity : embeddings.minSimilarity());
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
                    rs.getString("filename"), rs.getString("category"), rs.getString("snippet"),
                    rs.getBoolean("kw") ? MatchType.texto : MatchType.significado, rs.getDouble("score")),
                    vector, vector, maxDistance, query, query, limit);
        });
    }

    /**
     * Regras do resultado:
     * <ol>
     * <li>Quem contém as palavras buscadas vem primeiro, sempre ("texto").</li>
     * <li>Quem não contém só aparece se for parecido de verdade: similaridade acima do
     * corte do modelo ("significado"). Sem esse corte, a busca vetorial sempre devolve
     * "os mais próximos", mesmo que nenhum tenha nada a ver, e o usuário vê lixo.</li>
     * <li>Se nada passar, a lista vem vazia e o front diz que não encontrou.</li>
     * </ol>
     *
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
        // ts_headline recorta até 2 pedaços do trecho em volta das palavras encontradas.
        String headline = "StartSel=" + MARK_START + ", StopSel=" + MARK_END
                + ", MaxFragments=2, MaxWords=35, MinWords=15, FragmentDelimiter=\" … \"";
        return """
                with sem_candidates as (
                    -- ORDER BY + LIMIT do jeito que o índice HNSW entende; o corte por
                    -- similaridade vem depois, senão o planner não usa o índice.
                    select id, %1$s <=> %2$s as distance
                    from document_chunks
                    where embedding_model = '%3$s'
                    order by %1$s <=> %2$s
                    limit %4$d
                ), sem as (
                    select id, row_number() over (order by distance) as r, 'sem' as kind
                    from sem_candidates
                    where distance <= ?
                ), kw_candidates as (
                    select id, ts_rank_cd(tsv, q) as rank
                    from document_chunks, websearch_to_tsquery('portuguese', ?) q
                    where tsv @@ q
                    order by rank desc
                    limit %4$d
                ), kw as (
                    select id, row_number() over (order by rank desc) as r, 'kw' as kind
                    from kw_candidates
                ), fused as (
                    select id, sum(1.0 / (%5$d + r)) as score, bool_or(kind = 'kw') as kw
                    from (select * from sem union all select * from kw) u
                    group by id
                ), best as (
                    -- O melhor trecho de cada documento, dando preferência ao que contém
                    -- as palavras: o resultado é por documento.
                    select distinct on (c.document_id) c.document_id, c.content, f.score, f.kw
                    from fused f join document_chunks c on c.id = f.id
                    order by c.document_id, f.kw desc, f.score desc
                )
                select b.document_id, d.filename, d.category, b.kw, b.score,
                       case when b.kw
                            then ts_headline('portuguese', b.content, websearch_to_tsquery('portuguese', ?), '%6$s')
                            else left(b.content, 300)
                       end as snippet
                from best b join documents d on d.id = b.document_id
                order by b.kw desc, b.score desc
                limit ?
                """.formatted(vec, param, model, CANDIDATES, RRF_K, headline);
    }
}
