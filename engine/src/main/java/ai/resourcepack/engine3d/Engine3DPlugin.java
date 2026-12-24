package ai.resourcepack.engine3d;

import ai.resourcepack.common.text.MiniText;
import ai.resourcepack.engine3d.text.Messages;
import ai.resourcepack.engine3d.api.Engine3D;
import ai.resourcepack.engine3d.api.Model;
import ai.resourcepack.engine3d.api.ModelInstance;
import ai.resourcepack.engine3d.api.Mover;
import ai.resourcepack.engine3d.runtime.Engine;
import ai.resourcepack.common.update.UpdateCheck;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.nio.file.Path;
import java.util.Collection;
import java.util.Optional;

/** The plugin: everything it does lives in {@link Engine}; this hands it the jar and the API. */
public final class Engine3DPlugin extends JavaPlugin implements Engine3D {

    private Engine runtime;

    private ai.resourcepack.common.telemetry.Heartbeat heartbeat;

    /** This plugin's SpigotMC resource id: the number in its page's URL. */
    private static final int SPIGOT_RESOURCE = 139510;

    private UpdateCheck updates;

    @Override
    public void onLoad() {
        // Asked before the worlds load, so the answer is back for the startup banner.
        ai.resourcepack.common.update.UpdateCheck.early(this, SPIGOT_RESOURCE);
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        Messages.load(this);
        if (!ai.resourcepack.engine3d.runtime.GameVersion.serves(org.bukkit.Bukkit.getBukkitVersion())) {
            getLogger().severe(Messages.console("server-too-old", "version", org.bukkit.Bukkit.getBukkitVersion().split("-")[0]));
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        if (updates != null) updates.stop();
        updates = UpdateCheck.spigot(this, SPIGOT_RESOURCE)
                .name("3D Engine")
                .permission("3dengine.update")
                .enabledWhen(() -> getConfig().getBoolean("update-check", true))
                .player(this::tellUpdate);
        ai.resourcepack.common.banner.StartupBanner banner = ai.resourcepack.common.banner.StartupBanner.begin(this)
                .name("3D Engine")
                .tagline(Messages.console("tagline"))
                .docs("https://resourcepack.ai/docs/3d-engine")
                .updates(updates);
        banner.ok("Platform", ai.resourcepack.engine3d.runtime.platform.Platform.CURRENT.name());
        runtime = new Engine(this, getFile().toPath());
        runtime.enable();
        Engine3D.Holder.set(this);
        // Anonymous usage counting, the only telemetry this plugin has: a
        // random id, the online player count and the names of plugins that
        // depend on this one (3DPets and the rest). See Heartbeat for exactly
        // what goes.
        heartbeat = ai.resourcepack.common.telemetry.Heartbeat.of(this, "3d-engine")
                .enabledWhen(() -> getConfig().getBoolean("telemetry", true))
                .start();
        updates.start();
        banner.ok("Models", Messages.console("models-baking"));
        banner.print();
    }

    /** The join nudge: the sentence, then the link as one clickable piece. */
    private void tellUpdate(Player player, UpdateCheck.Update update) {
        BaseComponent words = TextComponent.fromLegacy(MiniText.legacy(Messages.get("commands.update",
                "latest", update.latest(), "running", update.running())) + " ");
        BaseComponent link = TextComponent.fromLegacy(MiniText.legacy(Messages.get("commands.update-link")));
        link.setClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, update.url()));
        link.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                new net.md_5.bungee.api.chat.hover.content.Text(update.url())));
        // Our Discord beside the download: where release notes and help are.
        net.md_5.bungee.api.chat.TextComponent dot = new net.md_5.bungee.api.chat.TextComponent(" · ");
        dot.setColor(net.md_5.bungee.api.ChatColor.DARK_GRAY);
        net.md_5.bungee.api.chat.TextComponent discord = new net.md_5.bungee.api.chat.TextComponent("Discord");
        discord.setColor(net.md_5.bungee.api.ChatColor.of("#8c9eff"));
        discord.setUnderlined(true);
        discord.setClickEvent(new net.md_5.bungee.api.chat.ClickEvent(net.md_5.bungee.api.chat.ClickEvent.Action.OPEN_URL,
                ai.resourcepack.common.banner.StartupBanner.DISCORD));
        discord.setHoverEvent(new net.md_5.bungee.api.chat.HoverEvent(net.md_5.bungee.api.chat.HoverEvent.Action.SHOW_TEXT,
                new net.md_5.bungee.api.chat.hover.content.Text(ai.resourcepack.common.banner.StartupBanner.DISCORD)));
        // All go in a fresh component: a deserialised one's extras can't be added to.
        player.spigot().sendMessage(new TextComponent(words, link, dot, discord));
    }

    @Override
    public void onDisable() {
        if (updates != null) updates.stop();
        if (heartbeat != null) heartbeat.stop();
        Engine3D.Holder.set(null);
        if (runtime != null) runtime.disable();
    }

    @Override
    public boolean ready() {
        return runtime.ready();
    }

    @Override
    public void whenReady(Runnable task) {
        runtime.whenReady(task);
    }

    @Override
    public Optional<Model> model(String name) {
        return runtime.model(name);
    }

    @Override
    public Collection<Model> models() {
        return runtime.models();
    }

    @Override
    public ModelInstance spawn(String model, Location at) {
        return runtime.spawn(model, at, false);
    }

    @Override
    public ModelInstance place(String model, Location at) {
        return runtime.spawn(model, at, true);
    }

    @Override
    public Mover mover(ModelInstance body, EntityType brain) {
        return runtime.mover(body, brain);
    }

    @Override
    public org.bukkit.inventory.ItemStack item(String model, String state) {
        return runtime.item(model, state);
    }

    @Override
    public java.util.Set<String> effects() {
        return runtime.effectNames();
    }

    @Override
    public ai.resourcepack.engine3d.api.EffectInstance effect(String name, Location at, double size) {
        return runtime.effect(name, at, size);
    }

    @Override
    public ai.resourcepack.engine3d.api.EffectInstance effect(String name, Location at, double size, org.bukkit.entity.Player except) {
        return runtime.effect(name, at, size, except);
    }

    @Override
    public ai.resourcepack.engine3d.api.EffectInstance viewModelEffect(String name, org.bukkit.entity.Player viewer, Location at, double size) {
        return runtime.viewModelEffect(name, viewer, at, size);
    }

    @Override
    public ai.resourcepack.engine3d.api.Particle particle(String name, Location at, org.bukkit.util.Vector velocity,
                                                          ai.resourcepack.engine3d.api.Particle.Options options) {
        return runtime.particle(name, at, velocity, options);
    }

    @Override
    public Collection<ModelInstance> instances() {
        return runtime.instances();
    }

    @Override
    public Optional<ModelInstance> instance(Entity entity) {
        return runtime.instance(entity);
    }

    @Override
    public Path modelsFolder() {
        return runtime.modelsFolder();
    }

    @Override
    public Path packFolder() {
        return runtime.packFolder();
    }
}
