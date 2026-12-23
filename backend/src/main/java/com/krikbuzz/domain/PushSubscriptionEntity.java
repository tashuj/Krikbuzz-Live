package com.krikbuzz.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "push_subscriptions")
public class PushSubscriptionEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    @Column(name = "match_id")
    public String matchId;
    public String endpoint;
    public String p256dh;
    public String auth;
    @Column(name = "created_at")
    public Instant createdAt = Instant.now();
}
