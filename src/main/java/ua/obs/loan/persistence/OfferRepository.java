package ua.obs.loan.persistence;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OfferRepository extends JpaRepository<OfferEntity, UUID> {
    @org.springframework.data.jpa.repository.Query("select o from OfferEntity o where o.active = true and o.validFrom <= :date and (o.validUntil is null or o.validUntil >= :date)")
    org.springframework.data.domain.Page<OfferEntity> available(java.time.LocalDate date, org.springframework.data.domain.Pageable pageable);
}
