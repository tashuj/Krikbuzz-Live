package com.krikbuzz.repo;

import com.krikbuzz.domain.PredictionEntity;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PredictionRepository extends JpaRepository<PredictionEntity, Long> {
    boolean existsByUserIdAndMatchIdAndInningsAndOverNo(Long userId, String matchId, int innings, int overNo);

    List<PredictionEntity> findByMatchIdAndInningsAndOverNoAndPointsIsNull(String matchId, int innings, int overNo);

    List<PredictionEntity> findByUserIdAndMatchIdOrderByInningsDescOverNoDesc(Long userId, String matchId);

    /** rows: [userId, name, totalPoints, scoredPredictions, correct] */
    @Query("""
        select u.id, u.name, coalesce(sum(p.points), 0), count(p.id),
               coalesce(sum(case when p.points = 10 then 1 else 0 end), 0)
        from PredictionEntity p, UserEntity u
        where p.userId = u.id and p.matchId = :matchId and p.points is not null
        group by u.id, u.name
        order by coalesce(sum(p.points), 0) desc, u.name asc
        """)
    List<Object[]> leaderboard(@Param("matchId") String matchId);
}
