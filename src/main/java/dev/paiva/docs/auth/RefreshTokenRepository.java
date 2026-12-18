package dev.paiva.docs.auth;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    @Transactional
    @Modifying
    @Query("update RefreshToken t set t.revokedAt = ?2 where t.userId = ?1 and t.revokedAt is null")
    int revokeAllForUser(UUID userId, Instant now);

    /**
     * Revoga só se ainda estiver ativo, num único UPDATE. Se duas requisições usarem o
     * mesmo token ao mesmo tempo, o banco garante que só uma recebe 1; a outra recebe 0.
     * Ler, conferir e depois gravar em passos separados deixaria as duas passarem.
     */
    @Transactional
    @Modifying
    @Query("update RefreshToken t set t.revokedAt = ?2 where t.id = ?1 and t.revokedAt is null")
    int revokeIfActive(UUID id, Instant now);
}
