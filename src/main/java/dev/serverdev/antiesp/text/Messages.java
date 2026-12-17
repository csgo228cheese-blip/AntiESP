package dev.serverdev.antiesp.text;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * messages.yml loader. Every player-facing string lives in the file; code passes named placeholders
 * and never builds user-visible text by concatenation. MiniMessage tags are parsed, placeholder
 * values are inserted unparsed (a player name containing tags cannot inject formatting).
 */
public final class Messages {
    private final MiniMessage miniMessage = MiniMessage.miniMessage();
    private final YamlConfiguration config;

    public Messages(JavaPlugin plugin) {
        File file = new File(plugin.getDataFolder(), "messages.yml");
        if (!file.exists()) {
            plugin.saveResource("messages.yml", false);
        }
        this.config = YamlConfiguration.loadConfiguration(file);
        // Keys added by a newer plugin version resolve from the bundled defaults so an existing
        // messages.yml is never overwritten or left with "missing message" holes after an update.
        try (var in = plugin.getResource("messages.yml")) {
            if (in != null) {
                YamlConfiguration defaults = YamlConfiguration.loadConfiguration(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
                this.config.setDefaults(defaults);
            }
        } catch (java.io.IOException e) {
            plugin.getLogger().warning("Could not load bundled messages.yml defaults: " + e.getMessage());
        }
    }

    public void send(CommandSender sender, String key) {
        send(sender, key, Map.of());
    }

    public void send(CommandSender sender, String key, Map<String, String> placeholders) {
        String raw = config.getString(key);
        if (raw == null) {
            sender.sendMessage(Component.text("[AntiESP] missing message: " + key));
            return;
        }
        String prefix = config.getString("prefix", "");
        List<TagResolver> resolvers = new ArrayList<>(placeholders.size());
        for (Map.Entry<String, String> e : placeholders.entrySet()) {
            resolvers.add(Placeholder.unparsed(e.getKey(), e.getValue() == null ? "" : e.getValue()));
        }
        Component body = miniMessage.deserialize(raw, TagResolver.resolver(resolvers));
        if (!key.startsWith("prefix") && !prefix.isEmpty()) {
            Component prefixComponent = miniMessage.deserialize(prefix, TagResolver.resolver(resolvers));
            sender.sendMessage(prefixComponent.append(body));
        } else {
            sender.sendMessage(body);
        }
    }

    /** Convenience for alternating key/value placeholder pairs. */
    public Map<String, String> placeholders(String... kv) {
        if (kv.length % 2 != 0) throw new IllegalArgumentException("placeholders need key/value pairs");
        Map<String, String> map = new HashMap<>(kv.length / 2);
        for (int i = 0; i < kv.length; i += 2) map.put(kv[i], kv[i + 1]);
        return map;
    }

    public String raw(String key, String fallback) {
        return config.getString(key, fallback);
    }
}