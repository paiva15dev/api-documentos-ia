package dev.paiva.docs.document;

import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import dev.paiva.docs.document.DocumentExceptions.DocumentNotFoundException;

/**
 * "Ctrl+F" dentro de um PDF: quantas vezes o termo aparece e a ocorrência número N,
 * com a página e um trecho em volta. Nunca devolve o documento inteiro: o front pede
 * uma ocorrência por vez (anterior/próxima).
 *
 * A contagem roda no banco, sem trazer o texto para a API: em cada página,
 * (tamanho do texto - tamanho do texto sem o termo) / tamanho do termo.
 */
@Service
class PageFinder {

    /** Caracteres de contexto antes e depois da ocorrência. */
    static final int CONTEXT = 160;
    static final String MARK_START = "\u0002";
    static final String MARK_END = "\u0003";

    /**
     * @param searchable false quando o PDF não tem texto por página (escaneado, ou
     *                   processado antes deste recurso existir).
     * @param index      posição desta ocorrência, a partir de 0.
     */
    record Occurrence(String query, int total, int index, Integer page, int pages, String snippet,
            boolean searchable) {
    }

    private final JdbcTemplate jdbc;
    private final OwnerScope scope;
    private final DocumentRepository documents;

    PageFinder(JdbcTemplate jdbc, OwnerScope scope, DocumentRepository documents) {
        this.jdbc = jdbc;
        this.scope = scope;
        this.documents = documents;
    }

    Occurrence find(UUID ownerId, UUID documentId, String query, int requested) {
        String q = TextFold.foldQuery(query);
        return scope.run(ownerId, () -> {
            Document doc = documents.findByIdAndOwnerId(documentId, ownerId)
                    .orElseThrow(DocumentNotFoundException::new);
            int pages = doc.getPages() == null ? 0 : doc.getPages();

            var totals = jdbc.queryForMap("""
                    select count(*) as stored,
                           coalesce(sum((length(folded) - length(replace(folded, ?, ''))) / length(?)), 0) as total
                    from document_pages where document_id = ?
                    """, q, q, documentId);
            boolean searchable = ((Number) totals.get("stored")).intValue() > 0;
            int total = ((Number) totals.get("total")).intValue();
            if (total == 0) {
                return new Occurrence(query, 0, 0, null, pages, null, searchable);
            }

            // Passou do fim volta para o começo (e vice-versa), como no Ctrl+F.
            int index = Math.floorMod(requested, total);

            // Acha a página da ocorrência N somando as contagens página a página.
            var row = jdbc.queryForMap("""
                    with counts as (
                        select page, (length(folded) - length(replace(folded, ?, ''))) / length(?) as n
                        from document_pages where document_id = ?
                    ), running as (
                        select page, n, sum(n) over (order by page) as upto from counts where n > 0
                    )
                    select r.page, ? - (r.upto - r.n) as nth, p.content, p.folded
                    from running r join document_pages p on p.document_id = ? and p.page = r.page
                    where r.upto > ?
                    order by r.page
                    limit 1
                    """, q, q, documentId, index, documentId, index);

            int page = ((Number) row.get("page")).intValue();
            int nth = ((Number) row.get("nth")).intValue();
            String snippet = snippet((String) row.get("content"), (String) row.get("folded"), q, nth);
            return new Occurrence(query, total, index, page, pages, snippet, true);
        });
    }

    /** Recorta o texto em volta da ocorrência número nth (0 = primeira) da página. */
    static String snippet(String content, String folded, String q, int nth) {
        int pos = -q.length();
        for (int i = 0; i <= nth; i++) {
            // Sem sobreposição, igual à contagem com replace() no banco.
            pos = folded.indexOf(q, pos + q.length());
        }
        int end = pos + q.length();
        int from = Math.max(0, pos - CONTEXT);
        int to = Math.min(content.length(), end + CONTEXT);
        // Começa e termina em palavra inteira.
        while (from > 0 && from < pos && !Character.isWhitespace(content.charAt(from - 1))) {
            from++;
        }
        while (to < content.length() && to > end && !Character.isWhitespace(content.charAt(to))) {
            to--;
        }
        String text = content.substring(from, pos) + MARK_START + content.substring(pos, end) + MARK_END
                + content.substring(end, to);
        text = text.replaceAll("\\s+", " ").strip();
        return (from > 0 ? "… " : "") + text + (to < content.length() ? " …" : "");
    }
}
