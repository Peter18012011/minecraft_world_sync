package com.worldsync;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.WorldSavePath;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class WorldSyncMod implements ClientModInitializer {
    private static final Logger log = LoggerFactory.getLogger("WorldSync-Main");

    private Path cfgDir;
    private Path worldsFile;
    private final Set<String> worlds = new HashSet<>();

    private CloudManager cloud;
    private KeyBinding key;

    private Path lastPath;
    private String lastName;

    private final ExecutorService pool = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "WorldSync-Worker");
        t.setDaemon(true);
        return t;
    });

    @Override
    public void onInitializeClient() {
        cfgDir = FabricLoader.getInstance().getConfigDir().resolve("worldsync");
        worldsFile = cfgDir.resolve("worldsync_worlds.txt");

        loadWorlds();
        cloud = new CloudManager(cfgDir);

        key = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.worldsync.toggle",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_K,
                "category.worldsync.title"
        ));

        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
        ClientPlayConnectionEvents.JOIN.register((handler, sender, mc) -> onJoin(mc));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> onLeave());

        log.info("[WorldSync] Мод инициализирован");
    }

    private void onTick(MinecraftClient mc) {
        while (key.wasPressed()) {
            if (!hasLocalWorld(mc)) {
                if (mc.player != null) {
                    mc.player.sendMessage(Text.literal("§c[WorldSync] Только для одиночной игры"), false);
                }
                continue;
            }

            Path path = getWorldPath(mc);
            String name = path.getFileName().toString();

            if (worlds.contains(name)) {
                worlds.remove(name);
                saveWorlds();
                mc.player.sendMessage(Text.literal("§e[WorldSync] Мир '" + name + "' удалён"), false);
            } else {
                worlds.add(name);
                saveWorlds();
                mc.player.sendMessage(Text.literal("§a[WorldSync] Мир '" + name + "' добавлен"), false);
                runSync(path, name);
            }
        }
    }

    private void onJoin(MinecraftClient mc) {
        if (!hasLocalWorld(mc)) {
            return;
        }

        Path path = getWorldPath(mc);
        String name = path.getFileName().toString();

        lastPath = path;
        lastName = name;

        if (worlds.contains(name)) {
            if (mc.player != null) {
                mc.player.sendMessage(Text.literal("§b[WorldSync] Синхронизация '" + name + "'..."), false);
            }
            runSync(path, name);
        }
    }

    private void onLeave() {
        if (lastPath != null && lastName != null && worlds.contains(lastName)) {
            runSync(lastPath, lastName);
        }
        lastPath = null;
        lastName = null;
    }

    private void runSync(Path path, String name) {
        pool.submit(() -> {
            try {
                Path zip = cfgDir.resolve("cache").resolve(name + ".zip");
                if (!WorldArchiver.createZipArchive(path, zip)) {
                    return;
                }
                if (cloud.uploadWorldArchive(zip, name + ".zip")) {
                    MinecraftClient.getInstance().execute(() -> {
                        if (MinecraftClient.getInstance().player != null) {
                            MinecraftClient.getInstance().player.sendMessage(
                                    Text.literal("§a[WorldSync] Мир '" + name + "' сохранён"), false
                            );
                        }
                    });
                }
            } catch (Exception e) {
                log.error("[WorldSync] Ошибка синхронизации {}", name, e);
            }
        });
    }

    private boolean hasLocalWorld(MinecraftClient mc) {
        return mc.player != null && mc.isIntegratedServerRunning() && mc.getServer() != null;
    }

    private Path getWorldPath(MinecraftClient mc) {
        return mc.getServer().getSavePath(WorldSavePath.ROOT).toAbsolutePath().normalize();
    }

    private void loadWorlds() {
        if (!Files.exists(worldsFile)) {
            return;
        }
        try {
            List<String> lines = Files.readAllLines(worldsFile, StandardCharsets.UTF_8);
            worlds.clear();
            for (String line : lines) {
                line = line.trim();
                if (!line.isEmpty() && !line.startsWith("#")) {
                    worlds.add(line);
                }
            }
        } catch (IOException e) {
            log.error("[WorldSync] Ошибка чтения списка миров", e);
        }
    }

    private void saveWorlds() {
        try {
            Files.createDirectories(worldsFile.getParent());
            Files.write(worldsFile, worlds, StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.error("[WorldSync] Ошибка сохранения списка миров", e);
        }
    }
}