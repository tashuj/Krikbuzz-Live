package com.krikbuzz.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "innings_summaries")
public class InningsSummaryEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    @Column(name = "match_id")
    public String matchId;
    public int innings;
    public String summary;
    public String highlights; // newline separated
    @Column(name = "created_at")
    public Instant createdAt = Instant.now();
}
