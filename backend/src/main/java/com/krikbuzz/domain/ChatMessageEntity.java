package com.krikbuzz.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "chat_messages")
public class ChatMessageEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    @Column(name = "match_id")
    public String matchId;
    @Column(name = "user_id")
    public Long userId;
    @Column(name = "user_name")
    public String userName;
    public String text;
    @Column(name = "created_at")
    public Instant createdAt = Instant.now();
}
