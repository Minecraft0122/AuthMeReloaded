package fr.xephi.authme.data.audit;

/**
 * Aggregated audit figures of one player.
 *
 * @param total number of records
 * @param logins number of successful logins
 * @param failures number of failed login attempts
 * @param firstAt UTC milliseconds of the oldest record, or null when there are none
 * @param lastAt UTC milliseconds of the newest record, or null when there are none
 */
public record AuditStats(int total, int logins, int failures, Long firstAt, Long lastAt) {

    public static AuditStats empty() {
        return new AuditStats(0, 0, 0, null, null);
    }
}
