package ai.resourcepack.engine3d.runtime;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which games can draw the models: 26.3 and newer, whose shaders the pack is
 * written in.
 *
 * <p>An older game can't compile them, and it answers a pack it can't load by
 * dropping every pack the server sent, everybody else's with it. So the pack
 * goes to nobody who would, and the plugin doesn't start on a server where that
 * is everybody.
 */
public final class GameVersion {

    /** The protocol of Minecraft 26.3. */
    private static final int OLDEST = 777;
    private static final Pattern VERSION = Pattern.compile("^(\\d+)\\.(\\d+)");

    private static boolean looked;
    private static Object via;
    private static Method playerVersion;

    private GameVersion() {
    }

    /** Whether a server that calls itself {@code version} ("26.3.1-R0.1-SNAPSHOT") is new enough. True when it doesn't say. */
    public static boolean serves(String version) {
        Matcher m = VERSION.matcher(version == null ? "" : version);
        if (!m.find()) return true;
        int major = Integer.parseInt(m.group(1));
        return major > 26 || major == 26 && Integer.parseInt(m.group(2)) >= 3;
    }

    /** Whether the player's own game can draw the models. Only ViaVersion lets one on whose version isn't the server's. */
    static boolean draws(Player player) {
        if (!looked) {
            looked = true;
            Plugin plugin = Bukkit.getPluginManager().getPlugin("ViaVersion");
            if (plugin != null && plugin.isEnabled()) {
                try {
                    ClassLoader loader = plugin.getClass().getClassLoader();
                    via = Class.forName("com.viaversion.viaversion.api.Via", true, loader).getMethod("getAPI").invoke(null);
                    playerVersion = Class.forName("com.viaversion.viaversion.api.ViaAPI", true, loader)
                            .getMethod("getPlayerVersion", UUID.class);
                } catch (ReflectiveOperationException | LinkageError e) {
                    via = null;
                }
            }
        }
        if (via == null) return true;
        try {
            int protocol = (int) playerVersion.invoke(via, player.getUniqueId());
            return protocol <= 0 || protocol >= OLDEST;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return true;
        }
    }
}
