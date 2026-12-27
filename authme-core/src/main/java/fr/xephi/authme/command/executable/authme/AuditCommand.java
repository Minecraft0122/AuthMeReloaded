package fr.xephi.authme.command.executable.authme;

import fr.xephi.authme.data.audit.AuditRecord;
import fr.xephi.authme.data.audit.AuditStats;
import fr.xephi.authme.message.MessageKey;
import org.bukkit.command.CommandSender;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * Command {@code /authme audit <player|recent|ip|stats> <value> [page]}.
 * Reads the audit table that all servers of a group share, so any server can answer for all servers.
 */
public class AuditCommand extends AbstractAuditCommand {

    private static final DateTimeFormatter TIME_FORMAT =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());
    private static final String NEVER = "-";

    @Override
    public void executeCommand(CommandSender sender, List<String> arguments) {
        String mode = arguments.get(0).toLowerCase(Locale.ROOT);
        switch (mode) {
            case "player" -> queryPlayer(sender, arguments);
            case "ip" -> queryIp(sender, arguments);
            case "stats" -> queryStats(sender, arguments);
            case "recent" -> queryRecent(sender, arguments);
            default -> sendMessage(sender, MessageKey.AUDIT_USAGE, "authme");
        }
    }

    private void queryPlayer(CommandSender sender, List<String> arguments) {
        if (arguments.size() < 2) {
            sendMessage(sender, MessageKey.AUDIT_USAGE, "authme");
            return;
        }
        String playerName = arguments.get(1);
        int page = parsePage(arguments, 2);
        query(sender,
            () -> new Page(auditService().countByPlayer(playerName),
                auditService().listByPlayer(playerName, PAGE_SIZE, (page - 1) * PAGE_SIZE)),
            (target, result) -> sendRecords(target, playerName, result.records(), result.total(), page));
    }

    private void queryIp(CommandSender sender, List<String> arguments) {
        if (arguments.size() < 2) {
            sendMessage(sender, MessageKey.AUDIT_USAGE, "authme");
            return;
        }
        String ip = arguments.get(1);
        int page = parsePage(arguments, 2);
        query(sender,
            () -> new Page(auditService().countByIp(ip),
                auditService().listByIp(ip, PAGE_SIZE, (page - 1) * PAGE_SIZE)),
            (target, result) -> sendRecords(target, ip, result.records(), result.total(), page));
    }

    private void queryStats(CommandSender sender, List<String> arguments) {
        if (arguments.size() < 2) {
            sendMessage(sender, MessageKey.AUDIT_USAGE, "authme");
            return;
        }
        String playerName = arguments.get(1);
        query(sender, () -> auditService().stats(playerName),
            (target, stats) -> sendStats(target, playerName, stats));
    }

    private void queryRecent(CommandSender sender, List<String> arguments) {
        // "recent 2" is accepted as page 2 for convenience
        int page = arguments.size() >= 2 && arguments.get(1).chars().allMatch(Character::isDigit)
            ? parsePage(arguments, 1) : 1;
        query(sender,
            () -> {
                List<AuditRecord> records = auditService().listRecent(PAGE_SIZE, (page - 1) * PAGE_SIZE);
                return new Page((page - 1) * PAGE_SIZE + records.size(), records);
            },
            (target, result) -> sendRecords(target, "recent", result.records(), result.total(), page));
    }

    private void sendStats(CommandSender target, String playerName, AuditStats stats) {
        if (stats.total() == 0) {
            sendMessage(target, MessageKey.AUDIT_NO_RECORDS, playerName);
            return;
        }
        sendMessage(target, MessageKey.AUDIT_STATS, playerName, String.valueOf(stats.total()),
            String.valueOf(stats.logins()), String.valueOf(stats.failures()),
            format(stats.firstAt()), format(stats.lastAt()));
    }

    private static String format(Long timestamp) {
        return timestamp == null ? NEVER : TIME_FORMAT.format(Instant.ofEpochMilli(timestamp));
    }

    /** One page of audit records together with the number of matching rows. */
    private record Page(int total, List<AuditRecord> records) {
    }
}
