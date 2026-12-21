package com.krikbuzz.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "matches")
public class MatchEntity {
    @Id
    public String id;
    public String title;
    @Column(name = "team_a")
    public String teamA;
    @Column(name = "team_b")
    public String teamB;
    @Column(name = "overs_limit")
    public int oversLimit;
    @Column(name = "created_at")
    public Instant createdAt = Instant.now();
}
