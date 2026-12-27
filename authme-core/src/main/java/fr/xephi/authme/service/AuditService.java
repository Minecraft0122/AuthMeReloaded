package fr.xephi.authme.service;

import fr.xephi.authme.ConsoleLogger;
import fr.xephi.authme.data.audit.AuditEntry;
import fr.xephi.authme.data.audit.AuditEventType;
import fr.xephi.authme.data.audit.AuditOutcome;
import fr.xephi.authme.data.audit.AuditRecord;
import fr.xephi.authme.data.audit.AuditRepository;
import fr.xephi.authme.data.audit.AuditStats;
import fr.xephi.authme.data.auth.ClientType;
import fr.xephi.authme.datasource.DataSource;
import fr.xephi.authme.datasource.DataSourceType;
import fr.xephi.authme.output.ConsoleLoggerFactory;
import fr.xephi.authme.settings.Settings;
import fr.xephi.authme.settings.properties.AuditSettings;
import fr.xephi.authme.settings.properties.DatabaseSettings;
import fr.xephi.authme.util.PlayerUtils;
import org.bukkit.Server;
import org.bukkit.entity.Player;

import javax.annotation.PostConstruct;
import javax.inject.Inject;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Records player join, register and login attempts and answers audit queries.
 * <p>
 * The table resides in the AuthMe database, so every server of a group that shares one MySQL
 * database can query the records of all servers. Recording is asynchronous: a database problem or a
 * full queue never blocks a login. Entries are dropped (and counted) instead.
 */
public class AuditService {

    private static final ConsoleLogger logger = ConsoleLoggerFactory.get(AuditService.class);
    private static final int MIN_QUEUE_SIZE = 64;
    private static final int MAX_SERVER_ID_LENGTH = 64;

    @Inject
    private Settings settings;
    @Inject
    private DataSource dataSource;
    @Inject
    private FloodgateService floodgateService;
    @Inject
    private Server server;
    @Inject
    private BukkitService bukkitService;

    private volatile AuditRepository repository;
    private volatile boolean running;
    private BlockingQueue<AuditEntry> queue;
    private Thread writer;
    private final AtomicLong droppedCount = new AtomicLong();
    private final AtomicLong failedCount = new AtomicLong();
    private volatile long lastDropWarning;

    AuditService() {
    }

    @PostConstruct
    public void initialize() {
        if (!Boolean.TRUE.equals(settings.getProperty(AuditSettings.ENABLED))) {
            return;
        }
        DataSourceType type = settings.getProperty(DatabaseSettings.BACKEND);
        if (!AuditRepository.supports(type)) {
            logger.info("The audit log needs MySQL, MariaDB or PostgreSQL; it stays disabled "
                + "with the " + type + " backend");
            return;
        }
        AuditRepository auditRepository = new AuditRepository(dataSource, type,
            settings.getProperty(AuditSettings.TABLE), resolveServerId());
        try {
            auditRepository.ensureTable();
        } catch (SQLException exception) {
            logger.logException("Could not create audit table '" + auditRepository.getTable() + "'", exception);
            return;
        }
        this.repository = auditRepository;
        this.queue = new ArrayBlockingQueue<>(
            Math.max(MIN_QUEUE_SIZE, settings.getProperty(AuditSettings.QUEUE_SIZE)));
        this.running = true;
        startWriter();
        scheduleRetention();
        logger.info("Audit log enabled in table '" + auditRepository.getTable()
            + "' as server '" + auditRepository.getServerId() + "'");
    }

    private void scheduleRetention() {
        if (settings.getProperty(AuditSettings.RETENTION_DAYS) <= 0) {
            return;
        }
        // Once per day, asynchronously; a failing purge must not affect the plugin.
        try {
            bukkitService.runTaskTimerAsynchronously(() -> {
                try {
                    int deleted = purgeExpired();
                    if (deleted > 0) {
                        logger.info("Deleted " + deleted + " audit entries past the retention period");
                    }
                } catch (Exception exception) {
                    logger.logException("Could not delete expired audit entries", exception);
                }
            }, 20L * 60L, 20L * 60L * 60L * 24L);
        } catch (RuntimeException exception) {
            // Some platforms (e.g. Folia) have no global async timer; retention then needs manual cleanup.
            logger.warning("Could not schedule the audit retention task: " + exception.getMessage());
        }
    }

    /** Stops the writer after flushing queued entries. Called when the plugin is disabled. */
    public void shutdown() {
        running = false;
        Thread thread = writer;
        if (thread != null) {
            thread.interrupt();
            try {
                thread.join(5000L);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        }
        writer = null;
    }

    public boolean isEnabled() {
        return running && repository != null;
    }

    // -------------------------------------------------------------------------
    // Recording
    // -------------------------------------------------------------------------

    public void recordJoin(Player player) {
        enqueue(player, AuditEventType.JOIN, AuditOutcome.SUCCESS, null, null);
    }

    public void recordRegister(Player player) {
        enqueue(player, AuditEventType.REGISTER, AuditOutcome.SUCCESS, null, null);
    }

    public void recordRegisterFailure(Player player, String reason) {
        enqueue(player, AuditEventType.REGISTER, AuditOutcome.FAILURE, null, reason);
    }

    public void recordLoginSuccess(Player player) {
        enqueue(player, AuditEventType.LOGIN, AuditOutcome.SUCCESS, Boolean.TRUE, null);
    }

    /** Records a login attempt that reached the password check and failed. */
    public void recordWrongPassword(Player player) {
        enqueue(player, AuditEventType.LOGIN, AuditOutcome.FAILURE, Boolean.FALSE, "wrong_password");
    }

    /** Records a login attempt that failed without a password check, e.g. an unknown account. */
    public void recordLoginFailure(Player player, String reason) {
        enqueue(player, AuditEventType.LOGIN, AuditOutcome.FAILURE, null, reason);
    }

    /** Records a login attempt that was rejected without checking the password. */
    public void recordLoginDenied(Player player, String reason) {
        enqueue(player, AuditEventType.LOGIN, AuditOutcome.DENIED, null, reason);
    }

    public void recordLogout(Player player) {
        if (settings.getProperty(AuditSettings.LOG_LOGOUT)) {
            enqueue(player, AuditEventType.LOGOUT, AuditOutcome.SUCCESS, null, null);
        }
    }

    public void recordTimeout(Player player) {
        if (settings.getProperty(AuditSettings.LOG_TIMEOUT)) {
            enqueue(player, AuditEventType.TIMEOUT, AuditOutcome.TIMEOUT, null, "login_timeout");
        }
    }

    private void enqueue(Player player, AuditEventType eventType, AuditOutcome outcome,
                         Boolean passwordCorrect, String reasonCode) {
        BlockingQueue<AuditEntry> target = queue;
        if (!running || target == null || player == null) {
            return;
        }
        AuditEntry entry = new AuditEntry(System.currentTimeMillis(), eventType, outcome, passwordCorrect,
            reasonCode, player.getName(), uuidOf(player), ipOf(player), clientTypeOf(player));
        if (!target.offer(entry)) {
            droppedCount.incrementAndGet();
            warnAboutDroppedEntries();
        }
    }

    private static String uuidOf(Player player) {
        try {
            return player.getUniqueId().toString();
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private static String ipOf(Player player) {
        try {
            return PlayerUtils.getPlayerIp(player);
        } catch (RuntimeException exception) {
            return "";
        }
    }

    private String clientTypeOf(Player player) {
        try {
            ClientType clientType = floodgateService.getClientType(player);
            return clientType == null || clientType == ClientType.UNKNOWN ? null : clientType.name();
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private void warnAboutDroppedEntries() {
        long now = System.currentTimeMillis();
        if (now - lastDropWarning > TimeUnit.MINUTES.toMillis(1)) {
            lastDropWarning = now;
            logger.warning("Audit log queue is full; " + droppedCount.get()
                + " entries were dropped. Increase settings.audit.queueSize or check the database.");
        }
    }

    private void startWriter() {
        long pollMillis = Math.max(1, settings.getProperty(AuditSettings.FLUSH_SECONDS)) * 1000L;
        writer = new Thread(() -> writeLoop(pollMillis), "AuthMe-audit-writer");
        writer.setDaemon(true);
        writer.start();
    }

    private void writeLoop(long pollMillis) {
        int batchSize = Math.max(1, settings.getProperty(AuditSettings.BATCH_SIZE));
        List<AuditEntry> batch = new ArrayList<>(batchSize);
        while (running || !queue.isEmpty()) {
            try {
                AuditEntry first = queue.poll(pollMillis, TimeUnit.MILLISECONDS);
                if (first == null) {
                    continue;
                }
                batch.add(first);
                queue.drainTo(batch, batchSize - 1);
                repository.insertAll(batch);
                batch.clear();
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception exception) {
                failedCount.addAndGet(batch.size());
                batch.clear();
                logger.logException("Could not write audit entries (" + failedCount.get()
                    + " failed so far)", exception);
            }
        }
        flushRemaining();
    }

    private void flushRemaining() {
        AuditRepository target = repository;
        if (target == null || queue.isEmpty()) {
            return;
        }
        List<AuditEntry> remaining = new ArrayList<>();
        queue.drainTo(remaining);
        try {
            target.insertAll(remaining);
        } catch (Exception exception) {
            logger.logException("Could not flush " + remaining.size() + " audit entries", exception);
        }
    }

    // -------------------------------------------------------------------------
    // Reading
    // -------------------------------------------------------------------------

    public List<AuditRecord> listByPlayer(String playerName, int limit, int offset) throws SQLException {
        return repository().listByPlayer(playerName, limit, offset);
    }

    public int countByPlayer(String playerName) throws SQLException {
        return repository().countByPlayer(playerName);
    }

    public List<AuditRecord> listByIp(String ip, int limit, int offset) throws SQLException {
        return repository().listByIp(ip, limit, offset);
    }

    public int countByIp(String ip) throws SQLException {
        return repository().countByIp(ip);
    }

    public List<AuditRecord> listRecent(int limit, int offset) throws SQLException {
        return repository().listRecent(limit, offset);
    }

    public AuditStats stats(String playerName) throws SQLException {
        return repository().stats(playerName);
    }

    /** Deletes records older than the configured retention period; returns the deleted row count. */
    public int purgeExpired() throws SQLException {
        int days = settings.getProperty(AuditSettings.RETENTION_DAYS);
        if (days <= 0) {
            return 0;
        }
        long threshold = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(days);
        return repository().deleteOlderThan(threshold);
    }

    private AuditRepository repository() {
        AuditRepository current = repository;
        if (current == null) {
            throw new IllegalStateException("The audit log is not enabled");
        }
        return current;
    }

    private String resolveServerId() {
        String configured = settings.getProperty(AuditSettings.SERVER_ID);
        if (configured != null && !configured.isBlank()) {
            return trimTo(configured.trim(), MAX_SERVER_ID_LENGTH);
        }
        try {
            String name = server.getName();
            if (name != null && !name.isBlank()) {
                return trimTo(name, MAX_SERVER_ID_LENGTH);
            }
        } catch (RuntimeException ignored) {
            // fall through to the port
        }
        try {
            return "port-" + server.getPort();
        } catch (RuntimeException exception) {
            return "unknown";
        }
    }

    private static String trimTo(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
