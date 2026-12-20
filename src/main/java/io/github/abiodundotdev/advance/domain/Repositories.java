package io.github.abiodundotdev.advance.domain;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface Repositories {
    interface Advances extends JpaRepository<Advance, UUID> {
        /** Row lock: sales for one merchant can arrive on several consumer threads at once. */
        @Lock(LockModeType.PESSIMISTIC_WRITE)
        @Query("select a from Advance a where a.merchantId = :merchantId and a.status = 'ACTIVE'")
        Optional<Advance> lockActiveFor(String merchantId);

        boolean existsByMerchantIdAndStatus(String merchantId, Advance.Status status);
    }

    interface Remittances extends JpaRepository<Remittance, Long> {
        boolean existsBySaleEventId(String saleEventId);

        List<Remittance> findByAdvanceIdOrderBySettledAtAsc(UUID advanceId);
    }
}
