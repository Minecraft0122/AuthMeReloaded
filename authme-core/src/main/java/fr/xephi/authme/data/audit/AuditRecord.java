package fr.xephi.authme.data.audit;

/**
 * One row of the audit log as read from the database.
 *
 * @param id the row id
 * @param occurredAt UTC milliseconds of the event
 * @param serverId the server the event happened on
 * @param eventType the kind of event
 * @param outcome the result of the event
 * @param passwordCorrect whether the supplied password was correct, or null when not checked
 * @param reasonCode machine-readable failure reason
 * @param playerName the player name
 * @param playerUuid the player UUID
 * @param ip the player IP address
 * @param clientType the client platform
 */
public record AuditRecord(long id,
                          long occurredAt,
                          String serverId,
                          AuditEventType eventType,
                          AuditOutcome outcome,
                          Boolean passwordCorrect,
                          String reasonCode,
                          String playerName,
                          String playerUuid,
                          String ip,
                          String clientType) {
}
