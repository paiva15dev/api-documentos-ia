package dev.paiva.docs.document;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/**
 * Todas as consultas filtram por owner_id explicitamente, mesmo com o Row Level
 * Security no banco. São duas camadas independentes: uma não substitui a outra.
 */
interface DocumentRepository extends JpaRepository<Document, UUID> {

    Optional<Document> findByIdAndOwnerId(UUID id, UUID ownerId);

    Optional<Document> findByOwnerIdAndSha256(UUID ownerId, String sha256);

    @Query("""
            select d from Document d
            where d.ownerId = ?1
            order by d.createdAt desc, d.id desc
            """)
    List<Document> firstPage(UUID ownerId, Limit limit);

    /**
     * Paginação por cursor: "me dê os documentos mais antigos que este". Diferente de
     * OFFSET, que lê e descarta todas as linhas das páginas anteriores, aqui o banco
     * pula direto para o ponto certo usando o índice. A página 1.000 custa o mesmo
     * que a página 1.
     */
    @Query("""
            select d from Document d
            where d.ownerId = ?1
              and (d.createdAt < ?2 or (d.createdAt = ?2 and d.id < ?3))
            order by d.createdAt desc, d.id desc
            """)
    List<Document> pageAfter(UUID ownerId, Instant createdAt, UUID id, Limit limit);

    // ---------- transições de status usadas pelo worker ----------
    //
    // Cada uma é um UPDATE condicional: só muda se o documento estiver no status
    // esperado. Se duas cópias da mesma mensagem chegarem a workers diferentes, ou se o
    // documento for apagado no meio, o UPDATE simplesmente afeta 0 linhas.

    @Modifying
    @Query("""
            update Document d set d.status = 'processing', d.attempts = d.attempts + 1
            where d.id = ?1 and d.ownerId = ?2 and d.status in ('pending', 'processing')
            """)
    int claim(UUID id, UUID ownerId);

    @Modifying
    @Query("""
            update Document d set d.status = 'done', d.pages = ?3, d.error = null, d.processedAt = ?8,
                d.summary = ?4, d.category = ?5, d.tags = ?6, d.aiModel = ?7
            where d.id = ?1 and d.ownerId = ?2 and d.status = 'processing'
            """)
    int markDone(UUID id, UUID ownerId, int pages, String summary, String category, String[] tags, String aiModel,
            Instant now);

    @Modifying
    @Query("""
            update Document d set d.status = 'failed', d.error = ?3, d.processedAt = ?4
            where d.id = ?1 and d.ownerId = ?2 and d.status in ('pending', 'processing')
            """)
    int markFailed(UUID id, UUID ownerId, String error, Instant now);
}
