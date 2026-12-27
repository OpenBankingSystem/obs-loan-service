package ua.obs.loan.persistence;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface ApplicationRepository extends JpaRepository<ApplicationEntity, UUID> {
    Optional<ApplicationEntity> findByClientIdAndIdempotencyKey(UUID clientId, String key);
    Optional<ApplicationEntity> findByIdAndClientId(UUID id, UUID clientId);
    Page<ApplicationEntity> findByClientId(UUID clientId, Pageable pageable);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from ApplicationEntity a where a.id = :id and a.clientId = :clientId")
    Optional<ApplicationEntity> lock(@Param("id") UUID id, @Param("clientId") UUID clientId);
}
