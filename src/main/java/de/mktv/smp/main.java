package de.mktv.smp;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class main extends JavaPlugin implements Listener {

    private static final String PREFIX = ChatColor.AQUA + "" + ChatColor.BOLD + "[SMP] " + ChatColor.RESET;
    private static final int BACKPACK_SIZE = 27;
    private static final String BACKPACK_TITLE = PREFIX + "Backpack";
    private static final String GLOBAL_BACKPACK_TITLE = PREFIX + "Global Backpack";
    private static final String STATUS_PATH = "statuses";
    private static final int TPA_WAIT_SECONDS = 5;
    private static final int TPA_REQUEST_TIMEOUT_SECONDS = 60;

    private final Map<UUID, Inventory> backpacks = new HashMap<>();
    private final Map<UUID, TeleportRequest> tpaRequests = new HashMap<>();
    private final Map<UUID, BukkitTask> tpaTimeoutTasks = new HashMap<>();
    private final Map<UUID, BukkitTask> teleportTasks = new HashMap<>();
    private final Map<UUID, Location> teleportStartLocations = new HashMap<>();
    private final Join joinListener = new Join(this);
    private final de.mktv.smp.command.Status statusCommand = new de.mktv.smp.command.Status(this);
    private final de.mktv.smp.command.Tban tbanCommand = new de.mktv.smp.command.Tban(this);
    private Inventory globalBackpack;
    private File saveFile;

    private YamlConfiguration saveConfig;
    private File unbanCodesFile;
    private YamlConfiguration unbanCodesConfig;

    @Override
    public void onEnable() {
        if (!getDataFolder().exists() && !getDataFolder().mkdirs()) {
            getLogger().warning("The plugin data folder could not be created.");
        }

        saveFile = new File(getDataFolder(), "save.yml");
        if (!saveFile.exists()) {
            saveResource("save.yml", false);
        }
        saveConfig = YamlConfiguration.loadConfiguration(saveFile);

        unbanCodesFile = new File(getServer().getWorldContainer(), "unbancodes.yml");
        if (!unbanCodesFile.exists()) {
            try {
                if (!unbanCodesFile.createNewFile()) {
                    getLogger().warning("The unbancodes.yml file could not be created.");
                }
            } catch (IOException exception) {
                getLogger().warning("The unbancodes.yml file could not be created: " + exception.getMessage());
            }
        }
        unbanCodesConfig = YamlConfiguration.loadConfiguration(unbanCodesFile);

        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(joinListener, this);
        getServer().getPluginManager().registerEvents(tbanCommand, this);
        if (getCommand("status") != null) {
            getCommand("status").setExecutor(statusCommand);
            getCommand("status").setTabCompleter(statusCommand);
        }
        if (getCommand("tban") != null) {
            getCommand("tban").setExecutor(tbanCommand);
            getCommand("tban").setTabCompleter(tbanCommand);
        }
        if (getCommand("tbanlist") != null) {
            getCommand("tbanlist").setExecutor(tbanCommand);
            getCommand("tbanlist").setTabCompleter(tbanCommand);
        }
        if (getCommand("unban") != null) {
            getCommand("unban").setExecutor(tbanCommand);
            getCommand("unban").setTabCompleter(tbanCommand);
        }

        for (Player player : Bukkit.getOnlinePlayers()) {
            applyStatus(player);
        }

        logCommandRegistration();
    }

    @Override
    public void onDisable() {
        for (Map.Entry<UUID, Inventory> entry : backpacks.entrySet()) {
            saveBackpack(entry.getKey(), entry.getValue());
        }
        if (globalBackpack != null) {
            saveGlobalBackpack(globalBackpack);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        return switch (command.getName().toLowerCase()) {
            case "backpack" -> openBackpack(sender);
            case "gbp" -> openGlobalBackpack(sender);
            case "spawn" -> teleportToSpawn(sender);
            case "setspawn" -> setSpawn(sender);
            case "tpa" -> sendTpaRequest(sender, args);
            case "tpahere" -> sendTpaHereRequest(sender, args);
            case "tpaccept" -> acceptTpaRequest(sender);
            case "tpdeny" -> denyTpaRequest(sender);
            default -> true;
        };
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if ((command.getName().equalsIgnoreCase("tpa") || command.getName().equalsIgnoreCase("tpahere"))
                && args.length == 1) {
            String input = args[0].toLowerCase();
            List<String> completions = new ArrayList<>();

            for (Player player : Bukkit.getOnlinePlayers()) {
                if (sender instanceof Player senderPlayer && player.equals(senderPlayer)) {
                    continue;
                }

                if (player.getName().toLowerCase().startsWith(input)) {
                    completions.add(player.getName());
                }
            }

            completions.sort(String.CASE_INSENSITIVE_ORDER);
            return completions;
        }

        return List.of();
    }

    private boolean openBackpack(CommandSender sender) {
        Player player = requirePlayer(sender);
        if (player == null) {
            return true;
        }

        Inventory backpack = backpacks.computeIfAbsent(player.getUniqueId(), this::loadBackpack);
        player.openInventory(backpack);
        return true;
    }

    private boolean openGlobalBackpack(CommandSender sender) {
        Player player = requirePlayer(sender);
        if (player == null) {
            return true;
        }

        if (globalBackpack == null) {
            globalBackpack = loadGlobalBackpack();
        }

        player.openInventory(globalBackpack);
        return true;
    }

    private boolean teleportToSpawn(CommandSender sender) {
        Player player = requirePlayer(sender);
        if (player == null) {
            return true;
        }

        Location spawn = loadSpawn();
        if (spawn == null) {
            sendError(player, "The spawn has not been set yet.");
            return true;
        }

        player.teleport(spawn);
        sendSuccess(player, "You have been teleported to spawn.");
        return true;
    }

    private boolean setSpawn(CommandSender sender) {
        Player player = requirePlayer(sender);
        if (player == null) {
            return true;
        }

        if (!player.hasPermission("smp.setspawn")) {
            sendError(player, "You do not have permission for this.");
            return true;
        }

        saveSpawn(player.getLocation());
        sendSuccess(player, "The spawn has been set.");
        return true;
    }

    private Player requirePlayer(CommandSender sender) {
        if (sender instanceof Player player) {
            return player;
        }

        sendError(sender, "Only players can use this command.");
        return null;
    }

    private void logCommandRegistration() {
        String[] commandNames = {"backpack", "gbp", "spawn", "setspawn", "status", "tban", "tbanlist", "unban", "tpa", "tpahere", "tpaccept", "tpdeny"};

        for (String commandName : commandNames) {
            if (getCommand(commandName) == null) {
                getLogger().warning("Command /" + commandName + " was not registered. Check whether the jar contains a plugin.yml and not a paper-plugin.yml.");
            } else {
                getLogger().info("Command /" + commandName + " was registered.");
            }
        }
    }

    private boolean sendTpaRequest(CommandSender sender, String[] args) {
        return sendTeleportRequest(sender, args, false);
    }

    private boolean sendTpaHereRequest(CommandSender sender, String[] args) {
        return sendTeleportRequest(sender, args, true);
    }

    private boolean sendTeleportRequest(CommandSender sender, String[] args, boolean hereRequest) {
        Player requester = requirePlayer(sender);
        if (requester == null) {
            return true;
        }

        if (args.length != 1) {
            sendWarning(requester, "Usage: " + ChatColor.YELLOW + (hereRequest ? "/tpahere <player>" : "/tpa <player>"));
            return true;
        }

        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) {
            sendError(requester, "That player was not found.");
            return true;
        }

        if (target.equals(requester)) {
            sendError(requester, "You cannot send a TPA request to yourself.");
            return true;
        }

        UUID targetId = target.getUniqueId();
        UUID requesterId = requester.getUniqueId();

        cancelTpaTimeout(targetId);
        tpaRequests.put(targetId, new TeleportRequest(requesterId, hereRequest));

        BukkitTask timeoutTask = Bukkit.getScheduler().runTaskLater(this, () -> {
            TeleportRequest pendingRequest = tpaRequests.get(targetId);
            if (pendingRequest == null || !requesterId.equals(pendingRequest.requesterId())) {
                return;
            }

            tpaRequests.remove(targetId);
            tpaTimeoutTasks.remove(targetId);

            sendWarning(requester, "Your TPA request to " + ChatColor.YELLOW + target.getName() + ChatColor.GOLD + " has expired.");
            sendWarning(target, "The TPA request from " + ChatColor.YELLOW + requester.getName() + ChatColor.GOLD + " has expired.");
        }, TPA_REQUEST_TIMEOUT_SECONDS * 20L);
        tpaTimeoutTasks.put(targetId, timeoutTask);

        sendSuccess(requester, "TPA request sent to " + ChatColor.YELLOW + target.getName() + ChatColor.GREEN + ".");
        if (hereRequest) {
            sendInfo(target, ChatColor.YELLOW + requester.getName() + ChatColor.AQUA + " wants you to teleport to them.");
        } else {
            sendInfo(target, ChatColor.YELLOW + requester.getName() + ChatColor.AQUA + " wants to teleport to you.");
        }
        sendInfo(target, "Use " + ChatColor.YELLOW + "/tpaccept" + ChatColor.AQUA + " to accept or " + ChatColor.YELLOW + "/tpdeny" + ChatColor.AQUA + " to deny.");
        return true;
    }

    private boolean acceptTpaRequest(CommandSender sender) {
        Player target = requirePlayer(sender);
        if (target == null) {
            return true;
        }

        UUID targetId = target.getUniqueId();
        TeleportRequest request = tpaRequests.remove(targetId);
        cancelTpaTimeout(targetId);

        if (request == null) {
            sendWarning(target, "You do not have an open TPA request.");
            return true;
        }

        Player requester = Bukkit.getPlayer(request.requesterId());
        if (requester == null) {
            sendError(target, "The player is no longer online.");
            return true;
        }

        if (request.hereRequest()) {
            startTeleportWarmup(target, requester);
            sendSuccess(target, "TPA accepted. Stay still for " + ChatColor.YELLOW + TPA_WAIT_SECONDS + ChatColor.GREEN + " seconds.");
            sendInfo(requester, ChatColor.YELLOW + target.getName() + ChatColor.AQUA + " accepted your TPAHere request.");
        } else {
            startTeleportWarmup(requester, target);
            sendSuccess(target, "You accepted the TPA request.");
            sendSuccess(requester, "TPA accepted. Stay still for " + ChatColor.YELLOW + TPA_WAIT_SECONDS + ChatColor.GREEN + " seconds.");
        }
        return true;
    }

    private boolean denyTpaRequest(CommandSender sender) {
        Player target = requirePlayer(sender);
        if (target == null) {
            return true;
        }

        UUID targetId = target.getUniqueId();
        TeleportRequest request = tpaRequests.remove(targetId);
        cancelTpaTimeout(targetId);

        if (request == null) {
            sendWarning(target, "You do not have an open TPA request.");
            return true;
        }

        Player requester = Bukkit.getPlayer(request.requesterId());
        if (requester != null) {
            sendError(requester, ChatColor.YELLOW + target.getName() + ChatColor.RED + " denied your TPA request.");
        }

        sendSuccess(target, "TPA request denied.");
        return true;
    }

    private void startTeleportWarmup(Player requester, Player target) {
        UUID requesterId = requester.getUniqueId();
        cancelTeleport(requesterId, false);

        teleportStartLocations.put(requesterId, requester.getLocation());
        BukkitTask task = Bukkit.getScheduler().runTaskLater(this, () -> {
            teleportTasks.remove(requesterId);
            teleportStartLocations.remove(requesterId);

            if (!requester.isOnline() || !target.isOnline()) {
                return;
            }

            requester.teleport(target.getLocation());
            sendSuccess(requester, "You have been teleported to " + ChatColor.YELLOW + target.getName() + ChatColor.GREEN + ".");
            sendInfo(target, ChatColor.YELLOW + requester.getName() + ChatColor.AQUA + " was teleported to you.");
        }, TPA_WAIT_SECONDS * 20L);

        teleportTasks.put(requesterId, task);
    }

    private void cancelTeleport(UUID playerId, boolean sendMessage) {
        BukkitTask task = teleportTasks.remove(playerId);
        teleportStartLocations.remove(playerId);

        if (task != null) {
            task.cancel();

            Player player = Bukkit.getPlayer(playerId);
            if (sendMessage && player != null) {
                sendError(player, "Teleport canceled because you moved.");
            }
        }
    }

    private void cancelTpaTimeout(UUID targetId) {
        BukkitTask task = tpaTimeoutTasks.remove(targetId);
        if (task != null) {
            task.cancel();
        }
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)) {
            return;
        }

        Inventory backpack = backpacks.get(player.getUniqueId());
        if (backpack == null || !event.getInventory().equals(backpack)) {
            if (globalBackpack == null || !event.getInventory().equals(globalBackpack)) {
                return;
            }

            saveGlobalBackpack(globalBackpack);
            return;
        }

        saveBackpack(player.getUniqueId(), backpack);
    }

    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        Location location = player.getLocation();

        player.sendMessage(PREFIX + ChatColor.RED + "You died at "
                + ChatColor.YELLOW + "X: " + location.getBlockX()
                + ChatColor.RED + " Y: " + ChatColor.YELLOW + location.getBlockY()
                + ChatColor.RED + " Z: " + ChatColor.YELLOW + location.getBlockZ()
                + ChatColor.RED + " World: " + ChatColor.YELLOW + location.getWorld().getName());
    }

    @EventHandler
    public void onPlayerMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        Location start = teleportStartLocations.get(player.getUniqueId());
        if (start == null || event.getTo() == null) {
            return;
        }

        Location to = event.getTo();
        if (!start.getWorld().equals(to.getWorld())
                || start.getBlockX() != to.getBlockX()
                || start.getBlockY() != to.getBlockY()
                || start.getBlockZ() != to.getBlockZ()) {
            cancelTeleport(player.getUniqueId(), true);
        }
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        applyStatus(event.getPlayer());
    }

    @EventHandler
    public void onAsyncPlayerChat(AsyncPlayerChatEvent event) {
        String status = getStatus(event.getPlayer().getUniqueId());
        String formattedStatus = (status == null || status.isBlank())
                ? "Status"
                : ChatColor.translateAlternateColorCodes('&', status);

        event.setFormat("" + formattedStatus + ChatColor.RESET + " <" + event.getPlayer().getName() + "> %2$s");
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID playerId = event.getPlayer().getUniqueId();

        cancelTeleport(playerId, false);
        tpaRequests.remove(playerId);
        cancelTpaTimeout(playerId);

        tpaRequests.entrySet().removeIf(entry -> {
            boolean requesterLeft = entry.getValue().requesterId().equals(playerId);
            if (requesterLeft) {
                cancelTpaTimeout(entry.getKey());
            }
            return requesterLeft;
        });
    }

    private Inventory loadBackpack(UUID playerId) {
        Inventory inventory = Bukkit.createInventory(null, BACKPACK_SIZE, BACKPACK_TITLE);
        String path = getBackpackPath(playerId);
        for (int slot = 0; slot < BACKPACK_SIZE; slot++) {
            ItemStack item = saveConfig.getItemStack(path + ".items." + slot);
            if (item != null && item.getType() != Material.AIR) {
                inventory.setItem(slot, item);
            }
        }

        return inventory;
    }

    private void saveBackpack(UUID playerId, Inventory inventory) {
        String path = getBackpackPath(playerId);

        for (int slot = 0; slot < BACKPACK_SIZE; slot++) {
            saveConfig.set(path + ".items." + slot, inventory.getItem(slot));
        }

        saveDataConfig();
    }

    private Inventory loadGlobalBackpack() {
        Inventory inventory = Bukkit.createInventory(null, BACKPACK_SIZE, GLOBAL_BACKPACK_TITLE);
        for (int slot = 0; slot < BACKPACK_SIZE; slot++) {
            ItemStack item = saveConfig.getItemStack("globalBackpack.items." + slot);
            if (item != null && item.getType() != Material.AIR) {
                inventory.setItem(slot, item);
            }
        }

        return inventory;
    }

    private void saveGlobalBackpack(Inventory inventory) {
        for (int slot = 0; slot < BACKPACK_SIZE; slot++) {
            saveConfig.set("globalBackpack.items." + slot, inventory.getItem(slot));
        }

        saveDataConfig();
    }

    private String getBackpackPath(UUID playerId) {
        return "backpacks." + playerId;
    }

    private String getStatusPath(UUID playerId) {
        return STATUS_PATH + "." + playerId;
    }

    public String getStatus(UUID playerId) {
        return saveConfig.getString(getStatusPath(playerId));
    }

    public boolean isClearKeyword(String value) {
        return value.equalsIgnoreCase("clear");
    }

    public void saveStatus(UUID playerId, String status) {
        saveConfig.set(getStatusPath(playerId), status);
        saveDataConfig();
    }

    public void applyStatus(Player player) {
        String status = getStatus(player.getUniqueId());
        if (status == null || status.isBlank()) {
            player.setDisplayName(player.getName());
            player.setPlayerListName(player.getName());
            return;
        }

        String formattedStatus = ChatColor.translateAlternateColorCodes('&', status);
        String fullName = formattedStatus + ChatColor.RESET + " " + player.getName();
        player.setDisplayName(fullName);
        player.setPlayerListName(fullName);
    }

    public String getPrefix() {
        return PREFIX;
    }

    private String getBanPath(UUID playerId) {
        return "tbans." + playerId;
    }

    public boolean isBanned(UUID playerId) {
        return saveConfig.contains(getBanPath(playerId) + ".name");
    }

    public String getBanName(UUID playerId) {
        return saveConfig.getString(getBanPath(playerId) + ".name");
    }

    public String getBanReason(UUID playerId) {
        return saveConfig.getString(getBanPath(playerId) + ".reason");
    }

    public String getBanIssuer(UUID playerId) {
        return saveConfig.getString(getBanPath(playerId) + ".bannedBy");
    }

    public long getBanTime(UUID playerId) {
        return saveConfig.getLong(getBanPath(playerId) + ".bannedAt");
    }

    public Long getBanExpiresAt(UUID playerId) {
        String path = getBanPath(playerId) + ".expiresAt";
        if (!saveConfig.contains(path)) {
            return null;
        }

        return saveConfig.getLong(path);
    }

    public boolean isBanExpired(UUID playerId) {
        Long expiresAt = getBanExpiresAt(playerId);
        return expiresAt != null && expiresAt > 0L && System.currentTimeMillis() >= expiresAt;
    }

    public void saveBan(UUID playerId, String name, String bannedBy, String reason) {
        saveBan(playerId, name, bannedBy, reason, null);
    }

    public void saveBan(UUID playerId, String name, String bannedBy, String reason, Long expiresAt) {
        String path = getBanPath(playerId);
        saveConfig.set(path + ".name", name);
        saveConfig.set(path + ".bannedBy", bannedBy);
        saveConfig.set(path + ".reason", reason);
        saveConfig.set(path + ".bannedAt", System.currentTimeMillis());
        saveConfig.set(path + ".expiresAt", expiresAt);
        saveDataConfig();
    }

    public void removeBan(UUID playerId) {
        saveConfig.set(getBanPath(playerId), null);
        removeUnbanCode(playerId);
        saveDataConfig();
    }

    public String saveUnbanCode(UUID playerId, String playerName) {
        String code = generateUnbanCode();
        String path = "codes." + playerId;
        unbanCodesConfig.set(path + ".name", playerName);
        unbanCodesConfig.set(path + ".code", code);
        unbanCodesConfig.set(path + ".createdAt", System.currentTimeMillis());
        saveUnbanCodesConfig();
        return code;
    }

    public String getUnbanCode(UUID playerId) {
        return unbanCodesConfig.getString("codes." + playerId + ".code");
    }

    public UUID findBannedPlayerIdByUnbanCode(String code) {
        var section = unbanCodesConfig.getConfigurationSection("codes");
        if (section == null) {
            return null;
        }

        for (String key : section.getKeys(false)) {
            UUID playerId;
            try {
                playerId = UUID.fromString(key);
            } catch (IllegalArgumentException exception) {
                continue;
            }

            String storedCode = getUnbanCode(playerId);
            if (storedCode != null && storedCode.equalsIgnoreCase(code)) {
                return playerId;
            }
        }

        return null;
    }

    public void removeUnbanCode(UUID playerId) {
        unbanCodesConfig.set("codes." + playerId, null);
        saveUnbanCodesConfig();
    }

    private String generateUnbanCode() {
        String alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        java.util.Random random = new java.util.Random();
        String code;

        do {
            StringBuilder builder = new StringBuilder(6);
            for (int i = 0; i < 6; i++) {
                builder.append(alphabet.charAt(random.nextInt(alphabet.length())));
            }
            code = builder.toString();
        } while (isUnbanCodeInUse(code));

        return code;
    }

    private boolean isUnbanCodeInUse(String code) {
        var section = unbanCodesConfig.getConfigurationSection("codes");
        if (section == null) {
            return false;
        }

        for (String key : section.getKeys(false)) {
            String existingCode = unbanCodesConfig.getString("codes." + key + ".code");
            if (code.equalsIgnoreCase(existingCode)) {
                return true;
            }
        }

        return false;
    }

    public UUID findBannedPlayerIdByName(String name) {
        var section = saveConfig.getConfigurationSection("tbans");
        if (section == null) {
            return null;
        }

        for (String key : section.getKeys(false)) {
            UUID playerId;
            try {
                playerId = UUID.fromString(key);
            } catch (IllegalArgumentException exception) {
                continue;
            }

            if (isBanExpired(playerId)) {
                removeBan(playerId);
                continue;
            }

            String storedName = getBanName(playerId);
            if (storedName != null && storedName.equalsIgnoreCase(name)) {
                return playerId;
            }
        }

        return null;
    }

    public List<String> getBannedNames() {
        return getActiveBannedNames();
    }

    public List<String> getActiveBannedNames() {
        List<String> names = new ArrayList<>();
        var section = saveConfig.getConfigurationSection("tbans");
        if (section == null) {
            return names;
        }

        for (String key : section.getKeys(false)) {
            UUID playerId;
            try {
                playerId = UUID.fromString(key);
            } catch (IllegalArgumentException exception) {
                continue;
            }

            if (isBanExpired(playerId)) {
                removeBan(playerId);
                continue;
            }

            String storedName = getBanName(playerId);
            if (storedName != null && !storedName.isBlank()) {
                names.add(storedName);
            }
        }

        names.sort(String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    public List<UUID> getBanPlayerIds() {
        List<UUID> ids = new ArrayList<>();
        var section = saveConfig.getConfigurationSection("tbans");
        if (section == null) {
            return ids;
        }

        for (String key : section.getKeys(false)) {
            UUID playerId;
            try {
                playerId = UUID.fromString(key);
            } catch (IllegalArgumentException exception) {
                continue;
            }

            if (isBanExpired(playerId)) {
                removeBan(playerId);
                continue;
            }

            ids.add(playerId);
        }

        return ids;
    }

    public List<String> getUnbanCodes() {
        List<String> codes = new ArrayList<>();
        var section = unbanCodesConfig.getConfigurationSection("codes");
        if (section == null) {
            return codes;
        }

        for (String key : section.getKeys(false)) {
            UUID playerId;
            try {
                playerId = UUID.fromString(key);
            } catch (IllegalArgumentException exception) {
                continue;
            }

            String code = getUnbanCode(playerId);
            if (code != null && !code.isBlank()) {
                codes.add(code);
            }
        }

        codes.sort(String.CASE_INSENSITIVE_ORDER);
        return codes;
    }

    private void saveUnbanCodesConfig() {
        try {
            unbanCodesConfig.save(unbanCodesFile);
        } catch (IOException exception) {
            getLogger().warning("The unbancodes.yml file could not be saved: " + exception.getMessage());
        }
    }

    private Location loadSpawn() {
        String worldName = saveConfig.getString("spawn.world");
        if (worldName == null) {
            return null;
        }

        World world = Bukkit.getWorld(worldName);
        if (world == null) {
            getLogger().warning("The spawn world '" + worldName + "' was not found.");
            return null;
        }

        return new Location(
                world,
                saveConfig.getDouble("spawn.x"),
                saveConfig.getDouble("spawn.y"),
                saveConfig.getDouble("spawn.z"),
                (float) saveConfig.getDouble("spawn.yaw"),
                (float) saveConfig.getDouble("spawn.pitch")
        );
    }

    private void saveSpawn(Location location) {
        saveConfig.set("spawn.world", location.getWorld().getName());
        saveConfig.set("spawn.x", location.getX());
        saveConfig.set("spawn.y", location.getY());
        saveConfig.set("spawn.z", location.getZ());
        saveConfig.set("spawn.yaw", location.getYaw());
        saveConfig.set("spawn.pitch", location.getPitch());
        saveDataConfig();
    }

    private void saveDataConfig() {
        try {
            saveConfig.save(saveFile);
        } catch (IOException exception) {
            getLogger().warning("The save.yml file could not be saved: " + exception.getMessage());
        }
    }

    private record TeleportRequest(UUID requesterId, boolean hereRequest) {
    }

    public void sendSuccess(CommandSender sender, String message) {
        sender.sendMessage(PREFIX + ChatColor.GREEN + message);
    }

    public void sendInfo(CommandSender sender, String message) {
        sender.sendMessage(PREFIX + ChatColor.AQUA + message);
    }

    public void sendWarning(CommandSender sender, String message) {
        sender.sendMessage(PREFIX + ChatColor.GOLD + message);
    }

    public void sendError(CommandSender sender, String message) {
        sender.sendMessage(PREFIX + ChatColor.RED + message);
    }
}
