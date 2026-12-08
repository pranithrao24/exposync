package com.exposync;

import com.exposync.user.Role;
import com.exposync.user.RoleCode;
import com.exposync.user.User;
import com.exposync.user.UserRole;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.mapping.Column;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class IdentityMappingTests {

    @Test
    void migrationSeedsExactlyTheSevenApprovedRoles() throws IOException {
        String migration = new ClassPathResource("db/migration/V1__identity_foundation.sql")
                .getContentAsString(StandardCharsets.UTF_8);
        String values = migration.substring(migration.indexOf("INSERT INTO roles (code) VALUES"));
        var codes = Pattern.compile("\\('([A-Z_]+)'\\)").matcher(values)
                .results().map(match -> match.group(1)).toList();

        assertThat(codes).containsExactly("STUDENT", "COLLEGE_ADMIN", "FACULTY_COORDINATOR",
                "INDUSTRY_ADMIN", "INDUSTRY_SUPERVISOR", "INDUSTRY_MENTOR", "PLATFORM_ADMIN");
        assertThat(codes).containsExactlyElementsOf(Arrays.stream(RoleCode.values()).map(Enum::name).toList());
    }

    @Test
    void mysqlDialectMapsIdentityColumnsAndForeignKeysWithoutOpeningADatabase() {
        var registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.dialect", "org.hibernate.dialect.MySQLDialect")
                .applySetting("hibernate.boot.allow_jdbc_metadata_access", false)
                .build();
        try {
            var metadata = new MetadataSources(registry)
                    .addAnnotatedClass(User.class)
                    .addAnnotatedClass(Role.class)
                    .addAnnotatedClass(UserRole.class)
                    .buildMetadata();
            var users = metadata.getEntityBinding(User.class.getName()).getTable();
            var roles = metadata.getEntityBinding(Role.class.getName()).getTable();
            var assignments = metadata.getEntityBinding(UserRole.class.getName()).getTable();

            assertThat(users.getName()).isEqualTo("users");
            assertThat(users.getColumns()).extracting(Column::getName)
                    .containsExactlyInAnyOrder("id", "email_normalized", "password_hash", "google_subject",
                            "status", "email_verified_at", "created_at", "updated_at");
            assertThat(users.getColumns()).filteredOn(Predicate.not(Column::isNullable)).extracting(Column::getName)
                    .containsExactlyInAnyOrder("id", "email_normalized", "status", "created_at", "updated_at");
            assertThat(users.getColumns()).filteredOn(column -> column.getName().endsWith("_at"))
                    .extracting(column -> column.getSqlType(metadata))
                    .containsOnly("datetime(6)");
            assertThat(roles.getName()).isEqualTo("roles");
            assertThat(roles.getColumns()).extracting(Column::getName).containsExactlyInAnyOrder("id", "code");
            assertThat(assignments.getName()).isEqualTo("user_roles");
            assertThat(assignments.getColumns()).extracting(Column::getName)
                    .containsExactlyInAnyOrder("user_id", "role_id", "assigned_at");
            assertThat(assignments.getPrimaryKey().getColumns()).extracting(Column::getName)
                    .containsExactlyInAnyOrder("user_id", "role_id");
            assertThat(assignments.getForeignKeyCollection()).extracting(key -> key.getReferencedTable().getName())
                    .containsExactlyInAnyOrder("users", "roles");
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }
}
