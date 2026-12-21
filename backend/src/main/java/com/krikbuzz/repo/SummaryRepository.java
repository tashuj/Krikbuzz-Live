package com.krikbuzz.repo;

import com.krikbuzz.domain.InningsSummaryEntity;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SummaryRepository extends JpaRepository<InningsSummaryEntity, Long> {
    Optional<InningsSummaryEntity> findByMatchIdAndInnings(String matchId, int innings);

    List<InningsSummaryEntity> findByMatchIdOrderByInningsDesc(String matchId, org.springframework.data.domain.Pageable page);
}
