package de.mktv.smp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

public class Join implements Listener {

    private final main plugin;

    public Join(main plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        String status = plugin.getStatus(e.getPlayer().getUniqueId());
        Component message = Component.text("[", NamedTextColor.GRAY)
                .append(Component.text("+", NamedTextColor.GREEN))
                .append(Component.text("] ", NamedTextColor.GRAY));

        if (status != null && !status.isBlank()) {
            Component statusComponent = LegacyComponentSerializer.legacyAmpersand().deserialize(status);
            String visibleStatus = PlainTextComponentSerializer.plainText().serialize(statusComponent).trim();

            if (!visibleStatus.isBlank()) {
                message = message
                        .append(statusComponent)
                        .append(Component.text(" ", NamedTextColor.GRAY));
            }
        }

        message = message.append(Component.text(e.getPlayer().getName(), NamedTextColor.WHITE));
        e.joinMessage(message);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        String status = plugin.getStatus(e.getPlayer().getUniqueId());
        Component message = Component.text("[", NamedTextColor.GRAY)
                .append(Component.text("-", NamedTextColor.RED))
                .append(Component.text("] ", NamedTextColor.GRAY));

        if (status != null && !status.isBlank()) {
            Component statusComponent = LegacyComponentSerializer.legacyAmpersand().deserialize(status);
            String visibleStatus = PlainTextComponentSerializer.plainText().serialize(statusComponent).trim();

            if (!visibleStatus.isBlank()) {
                message = message
                        .append(statusComponent)
                        .append(Component.text(" ", NamedTextColor.GRAY));
            }
        }

        message = message.append(Component.text(e.getPlayer().getName(), NamedTextColor.WHITE));
        e.quitMessage(message);
    }
}
