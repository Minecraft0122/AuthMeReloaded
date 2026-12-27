package fr.xephi.authme.command.executable.authme;

import fr.xephi.authme.command.ExecutableCommand;
import fr.xephi.authme.data.audit.AuditEventType;
import fr.xephi.authme.data.audit.AuditOutcome;
import fr.xephi.authme.data.audit.AuditRecord;
import fr.xephi.authme.message.MessageKey;
import fr.xephi.authme.message.Messages;
import fr.xephi.authme.service.AuditService;
import fr.xephi.authme.service.BukkitService;
import org.bukkit.command.CommandSender;

import javax.inject.Inject;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * Shared behavior of the {@code /authme audit} subcommands: the database query runs off the main
 * thread and the results are rendered through the message files.
 */
public abstract class AbstractAuditCommand implements ExecutableCommand {

    protected static final int PAGE_SIZE = 10;

    private static final DateTimeFormatter TIME_FORMAT =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    @Inject
    private AuditService auditService;
    @Inject
    private Messages messages;
    @Inject
    private BukkitService bukkitService;

    /** Sends a translated message, used for usage and error feedback. */
    protected void sendMessage(CommandSender sender, MessageKey key, String... replacements) {
        messages.send(sender, key, replacements);
    }

    /** The audit service shared by the audit subcommands. */
    protected AuditService auditService() {
        return auditService;
    }

    /**
     * Runs the query asynchronously.
     *
     * @param sender the command sender
     * @param query the database query
     * @param renderer renders the result for the sender
     */
    protected <T> void query(CommandSender sender, Callable<T> query, ResultRenderer<T> renderer) {
        if (!auditService.isEnabled()) {
            messages.send(sender, MessageKey.AUDIT_DISABLED);
            return;
        }
        bukkitService.runTaskAsynchronously(() -> {
            try {
                T result = query.call();
                renderer.render(sender, result);
            } catch (IllegalStateException exception) {
                messages.send(sender, MessageKey.AUDIT_DISABLED);
            } catch (Exception exception) {
                messages.send(sender, MessageKey.AUDIT_QUERY_FAILED);
            }
        });
    }

    /** Renders a query result for the command sender. */
    protected interface ResultRenderer<T> {
        void render(CommandSender sender, T result);
    }

    /** Parses an optional 1-based page argument. */
    protected static int parsePage(List<String> arguments, int index) {
        if (arguments.size() <= index) {
            return 1;
        }
        try {
            return Math.max(1, Integer.parseInt(arguments.get(index).trim()));
        } catch (NumberFormatException exception) {
            return 1;
        }
    }

    /** Sends the header and one line per record, or a "no records" message. */
    protected void sendRecords(CommandSender sender, String query, List<AuditRecord> records,
                               int total, int page) {
        if (records.isEmpty()) {
            messages.send(sender, MessageKey.AUDIT_NO_RECORDS, query);
            return;
        }
        int pages = Math.max(1, (total + PAGE_SIZE - 1) / PAGE_SIZE);
        messages.send(sender, MessageKey.AUDIT_HEADER, query, String.valueOf(total),
            String.valueOf(page), String.valueOf(pages));
        for (AuditRecord record : records) {
            messages.send(sender, MessageKey.AUDIT_ENTRY,
                TIME_FORMAT.format(Instant.ofEpochMilli(record.occurredAt())),
                record.serverId(),
                record.eventType().name(),
                messages.retrieveSingle(sender, resultKey(record)),
                record.ip());
        }
    }

    private static MessageKey resultKey(AuditRecord record) {
        if (record.passwordCorrect() != null) {
            return record.passwordCorrect() ? MessageKey.AUDIT_RESULT_SUCCESS
                : MessageKey.AUDIT_RESULT_WRONG_PASSWORD;
        }
        if (record.eventType() == AuditEventType.LOGIN && record.outcome() == AuditOutcome.SUCCESS) {
            return MessageKey.AUDIT_RESULT_SUCCESS;
        }
        return switch (record.outcome()) {
            case SUCCESS -> MessageKey.AUDIT_RESULT_SUCCESS;
            case FAILURE -> MessageKey.AUDIT_RESULT_FAILURE;
            case DENIED -> MessageKey.AUDIT_RESULT_DENIED;
            case TIMEOUT -> MessageKey.AUDIT_RESULT_TIMEOUT;
        };
    }
}
