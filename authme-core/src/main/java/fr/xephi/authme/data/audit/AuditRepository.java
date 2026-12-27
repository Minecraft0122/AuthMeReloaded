package fr.xephi.authme.data.audit;

import fr.xephi.authme.datasource.DataSource;
import fr.xephi.authme.datasource.DataSourceType;
import fr.xephi.authme.datasource.SqlConnectionSource;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Reads and writes the audit table through the connection of the configured AuthMe data source.
 * The table lives in the same database as the player data, so servers that share one MySQL database
 * automatically see each other's records.
 */
public class AuditRepository {

    /** Default table name, also used when the configured name is invalid. */
    public static final String DEFAULT_TABLE = "authme_audit_log";

    private static final String TABLE_NAME_PATTERN = "[A-Za-z0-9_]{1,64}";

    private final DataSource dataSource;
    private final DataSourceType type;
    private final String table;
    private final String serverId;

    public AuditRepository(DataSource dataSource, DataSourceType type, String tableName, String serverId) {
        this.dataSource = dataSource;
        this.type = type;
        this.table = tableName != null && tableName.matches(TABLE_NAME_PATTERN) ? tableName : DEFAULT_TABLE;
        this.serverId = serverId;
    }

    /**
     * Returns whether the audit log can be used with the given backend. A shared SQL database is required
     * so that all servers of a group store their records in one table.
     *
     * @param type the configured data source type
     * @return true if the audit log is supported
     */
    public static boolean supports(DataSourceType type) {
        return type == DataSourceType.MYSQL || type == DataSourceType.MARIADB
            || type == DataSourceType.POSTGRESQL;
    }

    public String getTable() {
        return table;
    }

    public String getServerId() {
        return serverId;
    }

    /** Creates the table and its indexes if they do not exist yet. */
    public void ensureTable() throws SQLException {
        try (Connection connection = openConnection(); Statement statement = connection.createStatement()) {
            statement.executeUpdate(createTableSql());
            if (type == DataSourceType.POSTGRESQL) {
                statement.executeUpdate("CREATE INDEX IF NOT EXISTS " + table + "_player_idx"
                    + " ON " + table + " (player_name_key, occurred_at)");
                statement.executeUpdate("CREATE INDEX IF NOT EXISTS " + table + "_time_idx"
                    + " ON " + table + " (occurred_at)");
                statement.executeUpdate("CREATE INDEX IF NOT EXISTS " + table + "_ip_idx"
                    + " ON " + table + " (ip, occurred_at)");
            }
        }
    }

    private String createTableSql() {
        if (type == DataSourceType.POSTGRESQL) {
            return "CREATE TABLE IF NOT EXISTS " + table + " ("
                + "id BIGSERIAL PRIMARY KEY,"
                + "occurred_at BIGINT NOT NULL,"
                + "server_id VARCHAR(64) NOT NULL,"
                + "event_type VARCHAR(16) NOT NULL,"
                + "outcome VARCHAR(16) NOT NULL,"
                + "password_correct SMALLINT NULL,"
                + "reason_code VARCHAR(32) NULL,"
                + "player_name VARCHAR(64) NOT NULL,"
                + "player_name_key VARCHAR(64) NOT NULL,"
                + "player_uuid VARCHAR(36) NULL,"
                + "ip VARCHAR(45) NOT NULL,"
                + "client_type VARCHAR(16) NULL)";
        }
        return "CREATE TABLE IF NOT EXISTS " + table + " ("
            + "id BIGINT NOT NULL AUTO_INCREMENT,"
            + "occurred_at BIGINT NOT NULL,"
            + "server_id VARCHAR(64) NOT NULL,"
            + "event_type VARCHAR(16) NOT NULL,"
            + "outcome VARCHAR(16) NOT NULL,"
            + "password_correct TINYINT NULL,"
            + "reason_code VARCHAR(32) NULL,"
            + "player_name VARCHAR(64) NOT NULL,"
            + "player_name_key VARCHAR(64) NOT NULL,"
            + "player_uuid VARCHAR(36) NULL,"
            + "ip VARCHAR(45) NOT NULL,"
            + "client_type VARCHAR(16) NULL,"
            + "PRIMARY KEY (id),"
            + "KEY idx_player_time (player_name_key, occurred_at),"
            + "KEY idx_time (occurred_at),"
            + "KEY idx_ip_time (ip, occurred_at)"
            + ") DEFAULT CHARSET=utf8mb4";
    }

    /** Inserts all entries in one transaction. */
    public void insertAll(List<AuditEntry> entries) throws SQLException {
        if (entries.isEmpty()) {
            return;
        }
        String sql = "INSERT INTO " + table + " (occurred_at, server_id, event_type, outcome,"
            + " password_correct, reason_code, player_name, player_name_key, player_uuid, ip, client_type)"
            + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (Connection connection = openConnection()) {
            boolean autoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                for (AuditEntry entry : entries) {
                    bind(statement, entry);
                    statement.addBatch();
                }
                statement.executeBatch();
                connection.commit();
            } catch (SQLException exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(autoCommit);
            }
        }
    }

    private void bind(PreparedStatement statement, AuditEntry entry) throws SQLException {
        statement.setLong(1, entry.occurredAt());
        statement.setString(2, serverId);
        statement.setString(3, entry.eventType().name());
        statement.setString(4, entry.outcome().name());
        if (entry.passwordCorrect() == null) {
            statement.setNull(5, Types.TINYINT);
        } else {
            statement.setInt(5, entry.passwordCorrect() ? 1 : 0);
        }
        statement.setString(6, entry.reasonCode());
        statement.setString(7, entry.playerName());
        statement.setString(8, entry.playerName().toLowerCase(Locale.ROOT));
        statement.setString(9, entry.playerUuid());
        statement.setString(10, entry.ip() == null ? "" : entry.ip());
        statement.setString(11, entry.clientType());
    }

    public List<AuditRecord> listByPlayer(String playerName, int limit, int offset) throws SQLException {
        return list(" WHERE player_name_key = ?", playerName.toLowerCase(Locale.ROOT), limit, offset);
    }

    public int countByPlayer(String playerName) throws SQLException {
        return count(" WHERE player_name_key = ?", playerName.toLowerCase(Locale.ROOT));
    }

    public List<AuditRecord> listByIp(String ip, int limit, int offset) throws SQLException {
        return list(" WHERE ip = ?", ip, limit, offset);
    }

    public int countByIp(String ip) throws SQLException {
        return count(" WHERE ip = ?", ip);
    }

    public List<AuditRecord> listRecent(int limit, int offset) throws SQLException {
        return list("", null, limit, offset);
    }

    public AuditStats stats(String playerName) throws SQLException {
        String sql = "SELECT COUNT(*),"
            + " SUM(CASE WHEN event_type = 'LOGIN' AND outcome = 'SUCCESS' THEN 1 ELSE 0 END),"
            + " SUM(CASE WHEN event_type = 'LOGIN' AND outcome <> 'SUCCESS' THEN 1 ELSE 0 END),"
            + " MIN(occurred_at), MAX(occurred_at)"
            + " FROM " + table + " WHERE player_name_key = ?";
        try (Connection connection = openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, playerName.toLowerCase(Locale.ROOT));
            try (ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next()) {
                    return AuditStats.empty();
                }
                long first = resultSet.getLong(4);
                Long firstAt = resultSet.wasNull() ? null : first;
                long last = resultSet.getLong(5);
                Long lastAt = resultSet.wasNull() ? null : last;
                return new AuditStats(resultSet.getInt(1), resultSet.getInt(2), resultSet.getInt(3),
                    firstAt, lastAt);
            }
        }
    }

    /** Deletes records older than the given UTC timestamp and returns the number of deleted rows. */
    public int deleteOlderThan(long timestamp) throws SQLException {
        try (Connection connection = openConnection();
             PreparedStatement statement = connection.prepareStatement(
                 "DELETE FROM " + table + " WHERE occurred_at < ?")) {
            statement.setLong(1, timestamp);
            return statement.executeUpdate();
        }
    }

    private List<AuditRecord> list(String where, String parameter, int limit, int offset) throws SQLException {
        String sql = "SELECT id, occurred_at, server_id, event_type, outcome, password_correct, reason_code,"
            + " player_name, player_uuid, ip, client_type FROM " + table + where
            + " ORDER BY occurred_at DESC, id DESC LIMIT ? OFFSET ?";
        try (Connection connection = openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            int index = 1;
            if (parameter != null) {
                statement.setString(index++, parameter);
            }
            statement.setInt(index++, limit);
            statement.setInt(index, Math.max(0, offset));
            List<AuditRecord> records = new ArrayList<>();
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    records.add(map(resultSet));
                }
            }
            return records;
        }
    }

    private int count(String where, String parameter) throws SQLException {
        try (Connection connection = openConnection();
             PreparedStatement statement = connection.prepareStatement(
                 "SELECT COUNT(*) FROM " + table + where)) {
            statement.setString(1, parameter);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next() ? resultSet.getInt(1) : 0;
            }
        }
    }

    private static AuditRecord map(ResultSet resultSet) throws SQLException {
        int correct = resultSet.getInt(6);
        Boolean passwordCorrect = resultSet.wasNull() ? null : correct == 1;
        return new AuditRecord(
            resultSet.getLong(1),
            resultSet.getLong(2),
            resultSet.getString(3),
            AuditEventType.valueOf(resultSet.getString(4)),
            AuditOutcome.valueOf(resultSet.getString(5)),
            passwordCorrect,
            resultSet.getString(7),
            resultSet.getString(8),
            resultSet.getString(9),
            resultSet.getString(10),
            resultSet.getString(11));
    }

    private Connection openConnection() throws SQLException {
        if (dataSource instanceof SqlConnectionSource sqlSource) {
            return sqlSource.getConnection();
        }
        throw new SQLException("The configured data source does not expose SQL connections");
    }
}