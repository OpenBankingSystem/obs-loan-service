package ua.obs.loan.persistence;

import java.util.*;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AgreementRepository extends JpaRepository<AgreementEntity,UUID> {
    Optional<AgreementEntity> findByIdAndClientId(UUID id,UUID clientId);
    Page<AgreementEntity> findByClientId(UUID clientId,Pageable page);
    List<AgreementEntity> findTop201ByClientIdOrderById(UUID clientId);
}
