package fr.xephi.authme.settings.properties;

import ch.jalu.configme.Comment;
import ch.jalu.configme.SettingsHolder;
import ch.jalu.configme.properties.Property;

import static ch.jalu.configme.properties.PropertyInitializer.newProperty;

/**
 * Settings of the player audit log (join, register and login history).
 */
public final class AuditSettings implements SettingsHolder {

    @Comment({
        "Record player join, register and login events in the database.",
        "Servers of a group that share one MySQL database see all records of each other."})
    public static final Property<Boolean> ENABLED =
        newProperty("settings.audit.enabled", true);

    @Comment("Name of the audit table. Must be identical on every server of a group.")
    public static final Property<String> TABLE =
        newProperty("settings.audit.table", "authme_audit_log");

    @Comment({
        "Identifier of this server in the audit log.",
        "Empty uses the server name from server.properties, then the server port."})
    public static final Property<String> SERVER_ID =
        newProperty("settings.audit.serverId", "");

    @Comment("Maximum queued entries. New entries are dropped when full; logins are never blocked.")
    public static final Property<Integer> QUEUE_SIZE =
        newProperty("settings.audit.queueSize", 8192);

    @Comment("Entries written per database batch.")
    public static final Property<Integer> BATCH_SIZE =
        newProperty("settings.audit.batchSize", 50);

    @Comment("Seconds between batch writes.")
    public static final Property<Integer> FLUSH_SECONDS =
        newProperty("settings.audit.flushSeconds", 1);

    @Comment("Delete records older than this many days. 0 keeps them forever.")
    public static final Property<Integer> RETENTION_DAYS =
        newProperty("settings.audit.retentionDays", 0);

    @Comment("Also record logout events.")
    public static final Property<Boolean> LOG_LOGOUT =
        newProperty("settings.audit.logLogout", false);

    @Comment("Also record players who join but do not authenticate before the timeout.")
    public static final Property<Boolean> LOG_TIMEOUT =
        newProperty("settings.audit.logTimeout", false);

    private AuditSettings() {
    }
}
