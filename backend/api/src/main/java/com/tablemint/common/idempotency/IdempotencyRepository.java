package com.tablemint.common.idempotency;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface IdempotencyRepository extends JpaRepository<IdempotencyRecord, UUID> {

    @Modifying
    @Query(value = """
            INSERT INTO idempotency_record (id, scope, idem_key, request_hash, response_status, response_body, created_at)
            VALUES (gen_random_uuid(), :scope, :idemKey, :requestHash, 0, NULL, :createdAt)
            ON CONFLICT (scope, idem_key) DO NOTHING
            """, nativeQuery = true)
    void insertPlaceholderIgnoreConflict(
            @Param("scope") String scope,
            @Param("idemKey") String idemKey,
            @Param("requestHash") String requestHash,
            @Param("createdAt") Instant createdAt
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM IdempotencyRecord r WHERE r.scope = :scope AND r.idemKey = :idemKey")
    Optional<IdempotencyRecord> findByScopeAndIdemKeyForUpdate(@Param("scope") String scope, @Param("idemKey") String idemKey);

    Optional<IdempotencyRecord> findByScopeAndIdemKey(String scope, String idemKey);

    @Modifying
    @Query("DELETE FROM IdempotencyRecord r WHERE r.createdAt < :cutoff")
    int deleteOlderThan(@Param("cutoff") Instant cutoff);
}
