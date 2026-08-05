package de.mktv.smp.command;

import de.mktv.smp.main;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.util.ChatPaginator;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class Tban implements CommandExecutor, TabCompleter, Listener {

    private static final Pattern DURATION_PATTERN = Pattern.compile("(?i)(\\d+)([smhdw])");
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm", Locale.ENGLISH)
            .withZone(ZoneId.systemDefault());

    private final main plugin;

    public Tban(main plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        return switch (command.getName().toLowerCase()) {
            case "tban" -> handleTban(sender, args);
            case "tbanlist" -> handleList(sender);
            case "unban" -> handleUnban(sender, args);
            default -> true;
        };
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        String commandName = command.getName().toLowerCase();
        if (commandName.equals("tban")) {
            return completeTban(args);
        }

        if (commandName.equals("unban") && args.length == 1) {
            List<String> completions = new ArrayList<>();
            completions.addAll(filterByPrefix(plugin.getBannedNames(), args[0]));
            completions.addAll(filterByPrefix(plugin.getUnbanCodes(), args[0]));
            return dedupeSorted(completions);
        }

        return List.of();
    }

    @EventHandler
    public void onPlayerLogin(PlayerLoginEvent event) {
        UUID playerId = event.getPlayer().getUniqueId();
        if (!plugin.isBanned(playerId)) {
            return;
        }

        if (plugin.isBanExpired(playerId)) {
            plugin.removeBan(playerId);
            return;
        }

        String reason = plugin.getBanReason(playerId);
        String bannedBy = plugin.getBanIssuer(playerId);
        Long expiresAt = plugin.getBanExpiresAt(playerId);
        String unbanCode = plugin.getUnbanCode(playerId);
        event.disallow(PlayerLoginEvent.Result.KICK_BANNED, buildKickMessage(event.getPlayer().getName(), reason, bannedBy, expiresAt, unbanCode));
    }

    private boolean handleTban(CommandSender sender, String[] args) {
        if (args.length == 0) {
            plugin.sendWarning(sender, "Usage: /tban <player> [duration] [reason]");
            plugin.sendInfo(sender, "Example: /tban Player 7d Griefing");
            plugin.sendInfo(sender, "Example: /tban Player Griefing");
            return true;
        }

        if (args[0].equalsIgnoreCase("info")) {
            return handleInfo(sender, args);
        }

        if (!hasBanPermission(sender)) {
            plugin.sendError(sender, "You do not have permission for this.");
            return true;
        }

        String targetName = args[0];
        OfflinePlayer target = resolveOfflinePlayer(targetName);
        if (target == null) {
            plugin.sendError(sender, "That player was not found.");
            return true;
        }

        UUID targetId = target.getUniqueId();
        String resolvedName = target.getName() != null ? target.getName() : targetName;

        if (plugin.isBanned(targetId)) {
            plugin.sendWarning(sender, "That player is already banned.");
            return true;
        }

        DurationParseResult duration = parseDurationAndReason(args);
        String reason = duration.reason();
        Long expiresAt = duration.expiresAt() == null ? null : System.currentTimeMillis() + duration.expiresAt();

        plugin.saveBan(targetId, resolvedName, sender.getName(), reason, expiresAt);
        String unbanCode = plugin.saveUnbanCode(targetId, resolvedName);

        if (target.isOnline() && target.getPlayer() != null) {
            target.getPlayer().kickPlayer(buildKickMessage(resolvedName, reason, sender.getName(), expiresAt, unbanCode));
        }

        if (expiresAt == null) {
            plugin.sendSuccess(sender, resolvedName + " has been banned until unbanned.");
        } else {
            plugin.sendSuccess(sender, resolvedName + " has been banned for " + formatDuration(duration.expiresAt()) + ".");
        }
        return true;
    }

    private boolean handleInfo(CommandSender sender, String[] args) {
        if (args.length != 2) {
            plugin.sendWarning(sender, "Usage: /tban info <player>");
            return true;
        }

        String targetName = args[1];
        UUID targetId = plugin.findBannedPlayerIdByName(targetName);
        if (targetId == null) {
            plugin.sendWarning(sender, "That player is not banned.");
            return true;
        }

        String resolvedName = plugin.getBanName(targetId);
        String reason = plugin.getBanReason(targetId);
        String bannedBy = plugin.getBanIssuer(targetId);
        Long expiresAt = plugin.getBanExpiresAt(targetId);
        long bannedAt = plugin.getBanTime(targetId);

        plugin.sendInfo(sender, "TBan info for " + ChatColor.YELLOW + resolvedName);
        plugin.sendInfo(sender, ChatColor.GRAY + "Banned by: " + ChatColor.YELLOW + safeText(bannedBy));
        plugin.sendInfo(sender, ChatColor.GRAY + "Reason: " + ChatColor.YELLOW + safeText(reason));
        plugin.sendInfo(sender, ChatColor.GRAY + "Banned at: " + ChatColor.YELLOW + formatDate(bannedAt));
        plugin.sendInfo(sender, ChatColor.GRAY + "Duration: " + ChatColor.YELLOW + formatDurationLine(expiresAt));
        if (expiresAt != null && expiresAt > 0L) {
            plugin.sendInfo(sender, ChatColor.GRAY + "Until: " + ChatColor.YELLOW + formatDate(expiresAt));
        }

        return true;
    }

    private boolean handleUnban(CommandSender sender, String[] args) {
        if (args.length != 1) {
            plugin.sendWarning(sender, "Usage: /unban <player|code>");
            return true;
        }

        UUID targetId = plugin.findBannedPlayerIdByName(args[0]);
        boolean usedCode = false;
        if (targetId == null) {
            targetId = plugin.findBannedPlayerIdByUnbanCode(args[0]);
            usedCode = targetId != null;
        }

        if (targetId == null) {
            plugin.sendWarning(sender, "That player is not banned or the code is invalid.");
            return true;
        }

        String resolvedName = plugin.getBanName(targetId);
        plugin.removeBan(targetId);
        plugin.sendSuccess(sender, (resolvedName != null ? resolvedName : args[0]) + " has been unbanned." + (usedCode ? " Code accepted." : ""));
        return true;
    }

    private boolean handleList(CommandSender sender) {
        List<UUID> ids = plugin.getBanPlayerIds();
        if (ids.isEmpty()) {
            plugin.sendInfo(sender, "No players are currently banned.");
            return true;
        }

        plugin.sendInfo(sender, "Banned players: " + ChatColor.YELLOW + ids.size());
        for (UUID playerId : ids) {
            String name = plugin.getBanName(playerId);
            String reason = plugin.getBanReason(playerId);
            String bannedBy = plugin.getBanIssuer(playerId);
            Long expiresAt = plugin.getBanExpiresAt(playerId);

            plugin.sendInfo(sender, ChatColor.GRAY + "- " + ChatColor.YELLOW + safeText(name));
            plugin.sendInfo(sender, ChatColor.GRAY + "  Duration: " + ChatColor.YELLOW + formatDurationLine(expiresAt));
            plugin.sendInfo(sender, ChatColor.GRAY + "  Reason: " + ChatColor.YELLOW + safeText(reason));
            plugin.sendInfo(sender, ChatColor.GRAY + "  By: " + ChatColor.YELLOW + safeText(bannedBy));
        }
        return true;
    }

    private List<String> completeTban(String[] args) {
        if (args.length == 1) {
            List<String> completions = new ArrayList<>();
            completions.addAll(filterByPrefix(List.of("info"), args[0]));
            completions.addAll(filterByPrefix(getOnlinePlayerNames(), args[0]));
            return dedupeSorted(completions);
        }

        if (args.length == 2 && args[0].equalsIgnoreCase("info")) {
            return filterByPrefix(plugin.getBannedNames(), args[1]);
        }

        if (args.length == 2 && !args[0].equalsIgnoreCase("info")) {
            return filterByPrefix(List.of("10m", "1h", "1d", "7d", "30d"), args[1]);
        }

        return List.of();
    }

    private OfflinePlayer resolveOfflinePlayer(String targetName) {
        Player online = Bukkit.getPlayerExact(targetName);
        if (online != null) {
            return online;
        }

        OfflinePlayer offline = Bukkit.getOfflinePlayer(targetName);
        if (offline.hasPlayedBefore() || (offline.getName() != null && offline.getName().equalsIgnoreCase(targetName))) {
            return offline;
        }

        return null;
    }

    private DurationParseResult parseDurationAndReason(String[] args) {
        if (args.length < 2) {
            return new DurationParseResult(null, "No reason specified");
        }

        Long durationMillis = parseDurationToken(args[1]);
        if (durationMillis == null) {
            String reason = joinArgs(args, 1);
            return new DurationParseResult(null, reason.isBlank() ? "No reason specified" : reason);
        }

        String reason = args.length > 2 ? joinArgs(args, 2) : "No reason specified";
        return new DurationParseResult(durationMillis, reason.isBlank() ? "No reason specified" : reason);
    }

    private Long parseDurationToken(String token) {
        Matcher matcher = DURATION_PATTERN.matcher(token);
        int index = 0;
        long total = 0L;

        while (matcher.find()) {
            if (matcher.start() != index) {
                return null;
            }

            index = matcher.end();
            long value = Long.parseLong(matcher.group(1));
            char unit = Character.toLowerCase(matcher.group(2).charAt(0));
            long unitMillis = switch (unit) {
                case 's' -> 1000L;
                case 'm' -> 60_000L;
                case 'h' -> 3_600_000L;
                case 'd' -> 86_400_000L;
                case 'w' -> 604_800_000L;
                default -> 0L;
            };

            if (unitMillis == 0L) {
                return null;
            }

            try {
                total = Math.addExact(total, Math.multiplyExact(value, unitMillis));
            } catch (ArithmeticException exception) {
                return null;
            }
        }

        if (index != token.length() || total <= 0L) {
            return null;
        }

        return total;
    }

    private String buildKickMessage(String playerName, String reason, String bannedBy, Long expiresAt, String unbanCode) {
        StringBuilder message = new StringBuilder()
                .append(plugin.getPrefix())
                .append("\n")
                .append("\n")
                .append(ChatColor.RED)
                .append("You are banned from the server.")
                .append("\n")
                .append("\n")
                .append(ChatColor.GRAY)
                .append("Player: ")
                .append(ChatColor.YELLOW)
                .append(playerName)
                .append("\n")
                .append("\n")
                .append(ChatColor.GRAY)
                .append("Duration: ")
                .append(ChatColor.YELLOW)
                .append(formatDurationLine(expiresAt));

        if (expiresAt != null && expiresAt > 0L) {
            message.append(ChatColor.GRAY)
                    .append(" (")
                    .append(ChatColor.YELLOW)
                    .append(formatDate(expiresAt))
                    .append(ChatColor.GRAY)
                    .append(")");
        }

        message.append("\n")
                .append("\n")
                .append(ChatColor.GRAY)
                .append("Reason: ")
                .append(ChatColor.YELLOW)
                .append(safeText(reason))
                .append("\n")
                .append(ChatColor.BLUE)
                .append("If you believe this is a mistake, contact your ")
                .append(ChatColor.AQUA)
                .append("Administrator.")
                .append("\n")
                .append(ChatColor.WHITE)
                .append("Your unban code: ")
                .append(ChatColor.YELLOW)
                .append(safeText(unbanCode));

        return message.toString();
    }

    private String formatDurationLine(Long expiresAt) {
        if (expiresAt == null || expiresAt <= 0L) {
            return ChatColor.RED + "Permanent";
        }

        long remaining = Math.max(0L, expiresAt - System.currentTimeMillis());
        return "Remaining " + formatDuration(remaining);
    }

    private String formatDuration(long millis) {
        long totalSeconds = Math.max(0L, millis / 1000L);
        long days = totalSeconds / 86_400L;
        totalSeconds %= 86_400L;
        long hours = totalSeconds / 3_600L;
        totalSeconds %= 3_600L;
        long minutes = totalSeconds / 60L;
        totalSeconds %= 60L;

        List<String> parts = new ArrayList<>();
        if (days > 0) {
            parts.add(days + "d");
        }
        if (hours > 0) {
            parts.add(hours + "h");
        }
        if (minutes > 0) {
            parts.add(minutes + "m");
        }
        if (parts.isEmpty()) {
            parts.add(totalSeconds + "s");
        }

        return String.join(" ", parts);
    }

    private String formatDate(long epochMillis) {
        return DATE_FORMAT.format(Instant.ofEpochMilli(epochMillis));
    }

    private String joinArgs(String[] args, int startIndex) {
        if (startIndex >= args.length) {
            return "";
        }

        StringBuilder builder = new StringBuilder();
        for (int i = startIndex; i < args.length; i++) {
            if (i > startIndex) {
                builder.append(' ');
            }
            builder.append(args[i]);
        }
        return builder.toString().trim();
    }

    private String safeText(String value) {
        return (value == null || value.isBlank()) ? "-" : value;
    }

    private boolean hasBanPermission(CommandSender sender) {
        return sender.hasPermission("smp.tban");
    }

    private List<String> filterByPrefix(List<String> values, String input) {
        String lowerInput = input.toLowerCase();
        List<String> completions = new ArrayList<>();
        for (String value : values) {
            if (value.toLowerCase().startsWith(lowerInput)) {
                completions.add(value);
            }
        }
        completions.sort(String.CASE_INSENSITIVE_ORDER);
        return completions;
    }

    private List<String> getOnlinePlayerNames() {
        List<String> names = new ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            names.add(player.getName());
        }
        names.sort(String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    private List<String> dedupeSorted(List<String> values) {
        return values.stream().distinct().sorted(String.CASE_INSENSITIVE_ORDER).toList();
    }

    private record DurationParseResult(Long expiresAt, String reason) {
    }
}
