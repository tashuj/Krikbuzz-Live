package com.krikbuzz.repo;

import com.krikbuzz.domain.MatchEntity;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MatchRepository extends JpaRepository<MatchEntity, String> {
    /** Exclusive row lock: serialises ball appends (and prediction locking) per match across instances. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from MatchEntity m where m.id = :id")
    Optional<MatchEntity> lockForWrite(@Param("id") String id);

    /** Shared row lock: predictions run concurrently but never interleave with a ball append. */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select m from MatchEntity m where m.id = :id")
    Optional<MatchEntity> lockForRead(@Param("id") String id);
}
