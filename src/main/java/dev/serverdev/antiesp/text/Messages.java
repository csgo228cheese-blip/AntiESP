package dev.serverdev.antiesp.text;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class Messages {
    private final MiniMessage miniMessage = MiniMessage.miniMessage();
    private final YamlConfiguration english;
    private final YamlConfiguration russian;
    private final boolean playerLocale;
    private final boolean defaultRussian;

    public Messages(JavaPlugin plugin) {
        YamlConfiguration config = YamlConfiguration.loadConfiguration(
                new File(plugin.getDataFolder(), "config.yml"));
        this.playerLocale = config.getBoolean("player-locale", true);
        this.defaultRussian = "ru_RU".equalsIgnoreCase(config.getString("language", "en_EN"));
        this.english = loadYaml(plugin, "messages.yml");
        this.russian = loadYaml(plugin, "messages_ru_RU.yml");
        this.russian.setDefaults(english);
    }

    private static YamlConfiguration loadYaml(JavaPlugin plugin, String resource) {
        File file = new File(plugin.getDataFolder(), resource);
        if (!file.exists()) {
            plugin.saveResource(resource, false);
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        try (var in = plugin.getResource(resource)) {
            if (in != null) {
                yaml.setDefaults(YamlConfiguration.loadConfiguration(
                        new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)));
            }
        } catch (java.io.IOException e) {
            plugin.getLogger().warning("Could not load bundled " + resource + " defaults: " + e.getMessage());
        }
        return yaml;
    }

    private YamlConfiguration yamlFor(CommandSender sender) {
        if (playerLocale) {
            if (sender instanceof Player player && "ru".equalsIgnoreCase(player.locale().getLanguage())) {
                return russian;
            }
            return english;
        }
        return defaultRussian ? russian : english;
    }

    public void send(CommandSender sender, String key) {
        send(sender, key, Map.of());
    }

    public void send(CommandSender sender, String key, Map<String, String> placeholders) {
        YamlConfiguration yaml = yamlFor(sender);
        String raw = yaml.getString(key);
        if (raw == null) {
            sender.sendMessage(Component.text("[AntiESP] missing message: " + key));
            return;
        }
        String prefix = yaml.getString("prefix", "");
        List<TagResolver> resolvers = resolvers(placeholders);
        Component body = miniMessage.deserialize(raw, TagResolver.resolver(resolvers));
        if (!key.startsWith("prefix") && !prefix.isEmpty()) {
            Component prefixComponent = miniMessage.deserialize(prefix, TagResolver.resolver(resolvers));
            sender.sendMessage(prefixComponent.append(body));
        } else {
            sender.sendMessage(body);
        }
    }

    public void sendList(CommandSender sender, String key) {
        sendList(sender, key, Map.of());
    }

    public void sendList(CommandSender sender, String key, Map<String, String> placeholders) {
        YamlConfiguration yaml = yamlFor(sender);
        String prefix = yaml.getString("prefix", "");
        List<TagResolver> resolvers = resolvers(placeholders);
        Component prefixComponent = prefix.isEmpty()
                ? Component.empty()
                : miniMessage.deserialize(prefix, TagResolver.resolver(resolvers));
        for (String line : yaml.getStringList(key)) {
            sender.sendMessage(prefixComponent.append(
                    miniMessage.deserialize(line, TagResolver.resolver(resolvers))));
        }
    }

    public String raw(String key, String fallback) {
        return english.getString(key, fallback);
    }

    public Map<String, String> placeholders(String... kv) {
        if (kv.length % 2 != 0) throw new IllegalArgumentException("placeholders need key/value pairs");
        Map<String, String> map = new HashMap<>(kv.length / 2);
        for (int i = 0; i < kv.length; i += 2) map.put(kv[i], kv[i + 1]);
        return map;
    }

    private List<TagResolver> resolvers(Map<String, String> placeholders) {
        List<TagResolver> resolvers = new ArrayList<>(placeholders.size());
        for (Map.Entry<String, String> e : placeholders.entrySet()) {
            resolvers.add(Placeholder.unparsed(e.getKey(), e.getValue() == null ? "" : e.getValue()));
        }
        return resolvers;
    }
}