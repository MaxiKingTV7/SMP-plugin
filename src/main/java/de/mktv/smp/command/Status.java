package de.mktv.smp.command;

import de.mktv.smp.main;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

public class Status implements CommandExecutor, TabCompleter {

    private final main plugin;

    public Status(main plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.sendError(sender, "Only players can use this command.");
            return true;
        }

        if (args.length == 0) {
            String currentStatus = plugin.getStatus(player.getUniqueId());
            if (currentStatus == null || currentStatus.isBlank()) {
                plugin.sendInfo(player, "You do not currently have a status.");
            } else {
                plugin.sendInfo(player, "Your status is: " + ChatColor.translateAlternateColorCodes('&', currentStatus));
            }

            plugin.sendInfo(player, "Usage: " + ChatColor.YELLOW + "/status <text>" + ChatColor.AQUA + " or " + ChatColor.YELLOW + "/status clear");
            return true;
        }

        if (args.length == 1 && plugin.isClearKeyword(args[0])) {
            plugin.saveStatus(player.getUniqueId(), null);
            plugin.applyStatus(player);
            plugin.sendSuccess(player, "Your status has been removed.");
            return true;
        }

        String status = String.join(" ", args).trim();
        if (status.isEmpty()) {
            plugin.sendWarning(player, "Usage: /status <text>");
            return true;
        }

        plugin.saveStatus(player.getUniqueId(), status);
        plugin.applyStatus(player);
        plugin.sendSuccess(player, "Your status has been set to " + ChatColor.translateAlternateColorCodes('&', status) + ChatColor.GREEN + ".");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1) {
            return List.of();
        }

        String input = args[0].toLowerCase();
        List<String> completions = new ArrayList<>();

        for (String suggestion : List.of("clear")) {
            if (suggestion.startsWith(input)) {
                completions.add(suggestion);
            }
        }

        return completions;
    }
}
