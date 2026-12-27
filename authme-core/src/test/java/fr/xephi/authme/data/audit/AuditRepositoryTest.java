package fr.xephi.authme.data.audit;

import fr.xephi.authme.datasource.DataSource;
import fr.xephi.authme.datasource.DataSourceType;
import fr.xephi.authme.datasource.SqlConnectionSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.withSettings;

/**
 * Test for {@link AuditRepository}. Uses an in-memory H2 database in PostgreSQL mode, which
 * accepts the portable DDL variant (BIGSERIAL + CREATE INDEX IF NOT EXISTS).
 */
class AuditRepositoryTest {

    private static final String URL = "jdbc:h2:mem:audit_%s;MODE=PostgreSQL;DB_CLOSE_DELAY=-1";

    private AuditRepository repository;

    @BeforeEach
    void createRepository() throws Exception {
        String url = URL.formatted(UUID.randomUUID().toString().replace("-", ""));
        DataSource dataSource = mock(DataSource.class,
            withSettings().extraInterfaces(SqlConnectionSource.class));
        // A new connection per call: the repository closes the connection it received.
        org.mockito.Mockito.when(((SqlConnectionSource) dataSource).getConnection())
            .thenAnswer(invocation -> DriverManager.getConnection(url, "sa", ""));
        repository = new AuditRepository(dataSource, DataSourceType.POSTGRESQL, "authme_audit_log", "lobby");
        repository.ensureTable();
    }

    @AfterEach
    void close() {
        repository = null;
    }

    @Test
    void createsTableIdempotently() throws Exception {
        repository.ensureTable();
        repository.ensureTable();
        assertThat(repository.getTable(), is("authme_audit_log"));
        assertThat(repository.getServerId(), is("lobby"));
    }

    @Test
    void storesPasswordCorrectAsThreeStateFlag() throws Exception {
        repository.insertAll(List.of(
            entry(1L, AuditEventType.LOGIN, AuditOutcome.SUCCESS, Boolean.TRUE),
            entry(2L, AuditEventType.LOGIN, AuditOutcome.FAILURE, Boolean.FALSE),
            entry(3L, AuditEventType.LOGIN, AuditOutcome.FAILURE, null)));

        List<AuditRecord> records = repository.listByPlayer("Steve", 10, 0);

        assertThat(records.size(), is(3));
        // newest first
        assertThat(records.stream().map(AuditRecord::passwordCorrect).toList(),
            contains(null, false, true));
        assertThat(records.get(0).serverId(), is("lobby"));
        assertThat(records.get(0).eventType(), is(AuditEventType.LOGIN));
    }

    @Test
    void listsAndCountsByPlayerCaseInsensitively() throws Exception {
        repository.insertAll(List.of(
            entry(10L, AuditEventType.JOIN, AuditOutcome.SUCCESS, null),
            entry(20L, AuditEventType.LOGIN, AuditOutcome.SUCCESS, Boolean.TRUE)));
        repository.insertAll(List.of(entry(30L, AuditEventType.LOGIN, AuditOutcome.FAILURE, Boolean.FALSE)));

        assertThat(repository.countByPlayer("STEVE"), is(3));
        assertThat(repository.countByPlayer("alex"), is(0));
        List<AuditRecord> page = repository.listByPlayer("steve", 1, 1);
        assertThat(page.size(), is(1));
        assertThat(page.get(0).occurredAt(), is(20L));
    }

    @Test
    void summarisesLoginsAndFailures() throws Exception {
        repository.insertAll(List.of(
            entry(1L, AuditEventType.JOIN, AuditOutcome.SUCCESS, null),
            entry(2L, AuditEventType.LOGIN, AuditOutcome.SUCCESS, Boolean.TRUE),
            entry(3L, AuditEventType.LOGIN, AuditOutcome.FAILURE, Boolean.FALSE),
            entry(4L, AuditEventType.LOGIN, AuditOutcome.DENIED, null),
            entry(5L, AuditEventType.LOGIN, AuditOutcome.SUCCESS, Boolean.TRUE)));

        AuditStats stats = repository.stats("Steve");

        assertThat(stats.total(), is(5));
        assertThat(stats.logins(), is(2));
        assertThat(stats.failures(), is(2));
        assertThat(stats.firstAt(), is(1L));
        assertThat(stats.lastAt(), is(5L));
    }

    @Test
    void returnsEmptyStatsForUnknownPlayer() throws Exception {
        AuditStats stats = repository.stats("Nobody");
        assertThat(stats.total(), is(0));
        assertThat(stats.firstAt(), is(nullValue()));
    }

    @Test
    void listsByIp() throws Exception {
        repository.insertAll(List.of(
            new AuditEntry(1L, AuditEventType.JOIN, AuditOutcome.SUCCESS, null, null,
                "Steve", null, "203.0.113.5", null),
            new AuditEntry(2L, AuditEventType.JOIN, AuditOutcome.SUCCESS, null, null,
                "Alex", null, "198.51.100.7", null)));

        List<AuditRecord> records = repository.listByIp("203.0.113.5", 10, 0);

        assertThat(records.size(), is(1));
        assertThat(records.get(0).playerName(), is("Steve"));
        assertThat(repository.countByIp("203.0.113.5"), is(1));
    }

    @Test
    void deletesEntriesOlderThanTheRetentionThreshold() throws Exception {
        repository.insertAll(List.of(
            entry(1_000L, AuditEventType.JOIN, AuditOutcome.SUCCESS, null),
            entry(5_000L, AuditEventType.JOIN, AuditOutcome.SUCCESS, null)));

        int deleted = repository.deleteOlderThan(3_000L);

        assertThat(deleted, is(1));
        assertThat(repository.countByPlayer("Steve"), is(1));
    }

    @Test
    void fallsBackToTheDefaultTableNameForUnsafeNames() {
        DataSource dataSource = mock(DataSource.class);
        AuditRepository fallback = new AuditRepository(dataSource, DataSourceType.POSTGRESQL,
            "bad name; DROP TABLE x", "lobby");
        assertThat(fallback.getTable(), is(AuditRepository.DEFAULT_TABLE));
    }

    @Test
    void supportsOnlySharedSqlBackends() {
        assertThat(AuditRepository.supports(DataSourceType.MYSQL), is(true));
        assertThat(AuditRepository.supports(DataSourceType.MARIADB), is(true));
        assertThat(AuditRepository.supports(DataSourceType.POSTGRESQL), is(true));
        assertThat(AuditRepository.supports(DataSourceType.SQLITE), is(false));
    }

    private static AuditEntry entry(long occurredAt, AuditEventType type, AuditOutcome outcome,
                                    Boolean passwordCorrect) {
        return new AuditEntry(occurredAt, type, outcome, passwordCorrect,
            passwordCorrect == null ? null : "wrong_password", "Steve", null, "203.0.113.5", "JAVA");
    }
}
