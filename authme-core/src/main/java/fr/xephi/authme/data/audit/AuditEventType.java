package fr.xephi.authme.data.audit;

/**
 * Kinds of player events stored in the audit log.
 */
public enum AuditEventType {

    /** Player joined the server, before any authentication. */
    JOIN,

    /** Player registered an account. */
    REGISTER,

    /** Player attempted to log in, successfully or not. */
    LOGIN,

    /** Player logged out. */
    LOGOUT,

    /** Player joined but did not authenticate before the configured timeout. */
    TIMEOUT
}
