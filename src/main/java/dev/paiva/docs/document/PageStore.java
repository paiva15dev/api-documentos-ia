package dev.paiva.docs.document;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Grava o texto de cada página. Roda dentro da transação do OwnerScope (RLS). */
@Component
class PageStore {

    private final JdbcTemplate jdbc;

    PageStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    void replace(UUID documentId, UUID ownerId, List<String> pages) {
        jdbc.update("delete from document_pages where document_id = ?", documentId);
        jdbc.batchUpdate("insert into document_pages (document_id, owner_id, page, content, folded) values (?, ?, ?, ?, ?)",
                IntStream.range(0, pages.size())
                        .mapToObj(i -> {
                            // O Postgres não aceita o caractere nulo em TEXT; alguns PDFs têm.
                            String text = pages.get(i).replace('\0', ' ');
                            return new Object[] { documentId, ownerId, i + 1, text, TextFold.fold(text) };
                        })
                        .toList());
    }
}
