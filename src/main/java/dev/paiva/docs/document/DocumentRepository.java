package dev.paiva.docs.document;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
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
}
