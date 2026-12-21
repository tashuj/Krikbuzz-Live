package com.krikbuzz.repo;

import com.krikbuzz.domain.BallEntity;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BallRepository extends JpaRepository<BallEntity, Long> {
    List<BallEntity> findByMatchIdAndSeqGreaterThanOrderBySeqAsc(String matchId, long seq, Pageable page);

    Optional<BallEntity> findFirstByMatchIdOrderBySeqDesc(String matchId);

    Optional<BallEntity> findByMatchIdAndSeq(String matchId, long seq);

    List<BallEntity> findByMatchIdAndInningsOrderBySeqAsc(String matchId, int innings);

    List<BallEntity> findByMatchIdAndInningsGreaterThanEqualOrderBySeqAsc(String matchId, int innings);

    List<BallEntity> findByMatchIdOrderBySeqDesc(String matchId, Pageable page);

    @Modifying
    @Query("update BallEntity b set b.commentary = :text where b.matchId = :matchId and b.seq = :seq")
    int updateCommentary(@Param("matchId") String matchId, @Param("seq") long seq, @Param("text") String text);

    @Query("select max(b.innings) from BallEntity b where b.matchId = :matchId")
    Integer maxInnings(@Param("matchId") String matchId);

    /** rows: [innings, runs, wickets, legalBalls] for the innings >= minInnings (the current round). */
    @Query("""
        select b.innings, sum(b.runsBat + b.extras),
               sum(case when b.wicket = true then 1 else 0 end),
               sum(case when b.legal = true then 1 else 0 end)
        from BallEntity b where b.matchId = :matchId and b.innings >= :minInnings
        group by b.innings order by b.innings
        """)
    List<Object[]> inningsTotals(@Param("matchId") String matchId, @Param("minInnings") int minInnings);
}
