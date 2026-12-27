package fr.xephi.authme.data.audit;

import java.util.Objects;

/**
 * Event to be written to the audit log.
 *
 * @param occurredAt UTC milliseconds of the event
 * @param eventType the kind of event
 * @param outcome the result of the event
 * @param passwordCorrect whether the supplied password was correct;
 *                        null when no password check happened (unknown user, captcha, ...)
 * @param reasonCode machine-readable failure reason, e.g. {@code wrong_password}
 * @param playerName the player name as reported by the server
 * @param playerUuid the player UUID, may be null
 * @param ip the player IP address
 * @param clientType the client platform, may be null
 */
public record AuditEntry(long occurredAt,
                         AuditEventType eventType,
                         AuditOutcome outcome,
                         Boolean passwordCorrect,
                         String reasonCode,
                         String playerName,
                         String playerUuid,
                         String ip,
                         String clientType) {

    public AuditEntry {
        Objects.requireNonNull(eventType, "eventType");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(playerName, "playerName");
    }
}
