package com.krikbuzz.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "balls")
public class BallEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    @Column(name = "match_id")
    public String matchId;
    public long seq;
    public int innings;
    @Column(name = "over_no")
    public int overNo;
    @Column(name = "ball_in_over")
    public int ballInOver;
    public boolean legal;
    public String batter;
    public String bowler;
    @Column(name = "runs_bat")
    public int runsBat;
    public int extras;
    @Column(name = "extra_type")
    public String extraType;
    public boolean wicket;
    @Column(name = "wicket_kind")
    public String wicketKind;
    @Column(name = "inn_runs")
    public int innRuns;
    @Column(name = "inn_wickets")
    public int innWickets;
    @Column(name = "inn_legal")
    public int innLegal;
    @Column(name = "innings_end")
    public boolean inningsEnd;
    public String commentary;
    @Column(name = "created_at")
    public Instant createdAt = Instant.now();

    public int totalRuns() { return runsBat + extras; }
}
