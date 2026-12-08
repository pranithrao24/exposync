package com.exposync.user;

import com.fasterxml.jackson.annotation.JsonIgnoreType;
import jakarta.persistence.*;

import java.io.Serializable;
import java.time.Instant;

@Entity
@Table(name = "user_roles")
@IdClass(UserRole.Key.class)
@JsonIgnoreType
public class UserRole {

    public record Key(Long user, Long role) implements Serializable {
    }

    @Id
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Id
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "role_id", nullable = false)
    private Role role;

    @Column(name = "assigned_at", nullable = false, insertable = false, updatable = false)
    private Instant assignedAt;

    protected UserRole() {
    }
}
