package ai.resourcepack.engine3d.text;

import ai.resourcepack.common.text.MessagesFile;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.Plugin;

import java.util.function.UnaryOperator;

/**
 * Every word the plugin says, out of {@code messages.yml} and nowhere in the
 * code; a line the server's copy does not have is the English one from the jar.
 * {@code commands} is what {@code /3d} answers, {@code usage} and {@code help} its
 * syntax, {@code problems} what can be wrong with a model or an effect and
 * {@code console} the log.
 *
 * <p>Colors are {@code &} codes. A value goes in after they are read, so
 * nothing in one is taken for a color.
 */
public final class Messages {

    private Messages() {
    }

    /** Reads the server's messages.yml, on start and on {@code /3d reload}. */
    public static void load(Plugin plugin) {
        ai.resourcepack.common.text.Messages.format(
                text -> ChatColor.translateAlternateColorCodes('&', text), UnaryOperator.identity());
        MessagesFile.load(plugin.getDataFolder().toPath(), plugin.getLogger()::warning);
    }

    /** A message by its whole key. */
    public static String get(String key, Object... values) {
        return ai.resourcepack.common.text.Messages.get(key, values);
    }

    /** Sends one of {@code commands}, unless the server has emptied it. */
    public static void tell(CommandSender to, String key, Object... values) {
        String text = get("commands." + key, values);
        if (!text.isEmpty()) to.sendMessage(text);
    }

    /** One of {@code problems}: what is wrong with a model or an effect. */
    public static String problem(String key, Object... values) {
        return get("problems." + key, values);
    }

    /** A line for the console. */
    public static String console(String key, Object... values) {
        return get("console." + key, values);
    }
}
