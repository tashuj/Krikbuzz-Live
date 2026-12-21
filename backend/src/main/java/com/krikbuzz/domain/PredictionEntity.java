package com.krikbuzz.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "predictions")
public class PredictionEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    @Column(name = "user_id")
    public Long userId;
    @Column(name = "match_id")
    public String matchId;
    public int innings;
    @Column(name = "over_no")
    public int overNo;
    public String bucket;
    public Integer points; // null until scored
    @Column(name = "created_at")
    public Instant createdAt = Instant.now();
}
