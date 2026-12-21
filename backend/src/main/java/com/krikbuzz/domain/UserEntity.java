package com.krikbuzz.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "users")
public class UserEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    public String email;
    public String name;
    @Column(name = "password_hash")
    public String passwordHash;
    public String role; // "fan" | "admin"
    @Column(name = "created_at")
    public Instant createdAt = Instant.now();
}
