package com.krikbuzz.repo;

import com.krikbuzz.domain.PushSubscriptionEntity;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface PushSubscriptionRepository extends JpaRepository<PushSubscriptionEntity, Long> {
    List<PushSubscriptionEntity> findByMatchId(String matchId);

    Optional<PushSubscriptionEntity> findByEndpoint(String endpoint);

    long countByMatchId(String matchId);

    @Transactional
    @Modifying
    @Query("delete from PushSubscriptionEntity s where s.endpoint = :endpoint")
    int deleteByEndpoint(@Param("endpoint") String endpoint);
}
