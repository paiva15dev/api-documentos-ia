package dev.paiva.docs.search;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Grava os trechos de um documento. Roda dentro da transação do OwnerScope (RLS). */
@Component
public class ChunkStore {

    private final JdbcTemplate jdbc;

    ChunkStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Troca todos os trechos do documento (reprocessar não duplica). */
    @Transactional(propagation = Propagation.MANDATORY)
    public void replace(UUID documentId, UUID ownerId, List<String> chunks, List<float[]> embeddings, String model) {
        jdbc.update("delete from document_chunks where document_id = ?", documentId);
        // batchUpdate: um ida e volta ao banco por lote, não um por trecho.
        jdbc.batchUpdate("""
                insert into document_chunks (document_id, owner_id, chunk_index, content, embedding, embedding_model)
                values (?, ?, ?, ?, cast(? as vector), ?)
                """, chunks.size() == 0 ? List.of() : java.util.stream.IntStream.range(0, chunks.size())
                .mapToObj(i -> new Object[] { documentId, ownerId, i, chunks.get(i), Vectors.literal(embeddings.get(i)),
                        model })
                .toList());
    }
}
