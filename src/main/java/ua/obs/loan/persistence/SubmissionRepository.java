package ua.obs.loan.persistence;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.*;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;

public interface SubmissionRepository extends JpaRepository<SubmissionEntity, UUID> {
    @Query("select s.id from SubmissionEntity s where s.completed = false and s.nextAttempt <= :now order by s.nextAttempt, s.id")
    List<UUID> due(Instant now, Pageable pageable);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from SubmissionEntity s where s.id = :id")
    Optional<SubmissionEntity> lock(UUID id);
}
