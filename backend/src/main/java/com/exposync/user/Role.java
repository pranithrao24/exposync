package com.exposync.user;

import com.fasterxml.jackson.annotation.JsonIgnoreType;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "roles")
@JsonIgnoreType
public class Role {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, unique = true, length = 32)
    private RoleCode code;

    protected Role() {
    }

    public RoleCode getCode() {
        return code;
    }
}
