package dev.toluwalase.jobapp;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;

import dev.toluwalase.jobapp.domain.AppUserRepository;
import dev.toluwalase.jobapp.domain.JobCategory;
import dev.toluwalase.jobapp.domain.JobPosting;
import dev.toluwalase.jobapp.domain.JobPostingRepository;
import dev.toluwalase.jobapp.service.ProfileService;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;

/**
 * Boots the real {@code prod} profile against an embedded PostgreSQL to check that the
 * Flyway migrations match the JPA mappings ({@code ddl-auto=validate}) both on a fresh
 * database and on a database created by v1 (the V1 schema, i.e. what Hibernate
 * {@code ddl-auto=update} generated, with data and no Flyway history).
 */
class FlywayPostgresMigrationTest {

    @Test
    @DisplayName("Fresh PostgreSQL: Flyway builds the schema and Hibernate validation passes")
    void freshDatabase() throws Exception {
        try (EmbeddedPostgres pg = EmbeddedPostgres.start();
             ConfigurableApplicationContext app = startProd(pg)) {

            JdbcTemplate jdbc = app.getBean(JdbcTemplate.class);
            assertThat(appliedMigrations(jdbc)).containsExactly(
                    Map.of("version", "1", "type", "SQL"),
                    Map.of("version", "2", "type", "SQL"),
                    Map.of("version", "3", "type", "SQL"));

            // Prod never seeds the demo account.
            assertThat(app.getBean(AppUserRepository.class).existsByUsername("tolu")).isFalse();

            // Writes through every mapped enum/check constraint work on real PostgreSQL.
            app.getBean(ProfileService.class).createUserWithProfile(
                    "pguser", "pg@example.com", "{bcrypt}x", JobCategory.HEALTHCARE);
            app.getBean(JobPostingRepository.class).save(new JobPosting("ext-1", JobCategory.LAW_LEGAL,
                    "Counsel", "Firm", "Helsinki", "desc", "GDPR", "https://example.com", "Test",
                    LocalDateTime.now()));
            assertThat(jdbc.queryForObject("select count(*) from spring_session", Integer.class)).isZero();
        }
    }

    @Test
    @DisplayName("Existing v1 database: baselined at V1, only later migrations run, data kept")
    void upgradeFromV1Database() throws Exception {
        try (EmbeddedPostgres pg = EmbeddedPostgres.start()) {
            // 1. Recreate a v1 deployment: the v1 Hibernate-generated schema (V1 script),
            //    some data, and no Flyway history table.
            JdbcTemplate v1 = new JdbcTemplate(pg.getPostgresDatabase());
            String v1Schema = new String(new ClassPathResource("db/migration/V1__baseline_schema.sql")
                    .getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            for (String statement : v1Schema.replaceAll("(?m)^--.*$", "").split(";")) {
                if (!statement.isBlank()) {
                    v1.execute(statement);
                }
            }
            v1.update("insert into app_users (username, email, password_hash, oauth_provider, role) "
                    + "values ('existing', 'existing@example.com', 'c2FsdA==:aGFzaA==', 'LOCAL', 'ROLE_USER')");
            v1.update("insert into job_postings (external_id, category, title, company, scraped_at) "
                    + "values ('ext-1', 'TECHNOLOGY', 'Dev', 'Acme', now())");
            v1.update("insert into application_kits (user_id, job_id, status, updated_at) "
                    + "select u.id, j.id, 'DRAFT', timestamp '2026-01-02 03:04:05' from app_users u, job_postings j");

            // 2. Boot this version on top of it with the real prod configuration.
            try (ConfigurableApplicationContext app = startProd(pg)) {
                JdbcTemplate jdbc = app.getBean(JdbcTemplate.class);
                assertThat(appliedMigrations(jdbc)).containsExactly(
                        Map.of("version", "1", "type", "BASELINE"),
                        Map.of("version", "2", "type", "SQL"),
                        Map.of("version", "3", "type", "SQL"));
                assertThat(app.getBean(AppUserRepository.class).existsByUsername("existing")).isTrue();
                assertThat(jdbc.queryForObject("select count(*) from spring_session", Integer.class)).isZero();
                // V3 backfilled created_at from updated_at for existing kits.
                assertThat(jdbc.queryForObject("select created_at = updated_at from application_kits", Boolean.class))
                        .isTrue();
            }
        }
    }

    private static ConfigurableApplicationContext startProd(EmbeddedPostgres pg, String... overrides) {
        String[] base = {
                "--spring.profiles.active=prod",
                "--server.port=0",
                "--DB_SERVICE_HOST=localhost",
                "--DB_SERVICE_PORT=" + pg.getPort(),
                "--DB_NAME=postgres",
                "--DB_USER=postgres",
                "--DB_PASSWORD=postgres",
        };
        String[] args = new String[base.length + overrides.length];
        System.arraycopy(base, 0, args, 0, base.length);
        System.arraycopy(overrides, 0, args, base.length, overrides.length);
        return new SpringApplicationBuilder(JobappApplication.class).run(args);
    }

    private static List<Map<String, String>> appliedMigrations(JdbcTemplate jdbc) {
        return jdbc.query(
                "select version, type from flyway_schema_history where success order by installed_rank",
                (rs, i) -> Map.of("version", rs.getString("version"), "type", rs.getString("type")));
    }
}
