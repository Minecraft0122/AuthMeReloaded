package fr.xephi.authme.data.audit;

/**
 * Result of an audited event.
 */
public enum AuditOutcome {

    /** The action succeeded. */
    SUCCESS,

    /** The action failed, e.g. a wrong password. */
    FAILURE,

    /** The action never ran, e.g. blocked by a captcha or a temporary ban. */
    DENIED,

    /** The player left or timed out before authenticating. */
    TIMEOUT
}
