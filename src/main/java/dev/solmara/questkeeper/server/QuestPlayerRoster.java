package dev.solmara.questkeeper.server;

import com.mojang.logging.LogUtils;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Remembers account names per world, independently of quest activity and the profile cache. */
final class QuestPlayerRoster extends SavedData {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Factory<QuestPlayerRoster> FACTORY = new Factory<>(QuestPlayerRoster::new, QuestPlayerRoster::load);
    private final Map<UUID, String> players = new HashMap<>();
    private final Map<UUID, Long> lastSeen = new HashMap<>();
    private boolean checkedPlayerSaves;

    static QuestPlayerRoster get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, "questkeeper_roster");
    }

    void remember(UUID id, String account) {
        if (!account.equals(players.put(id, account))) {
            setDirty();
        }
    }

    void seen(UUID id, String account) {
        remember(id, account);
        updateLastSeen(id, System.currentTimeMillis());
    }

    long lastSeen(UUID id) {
        return lastSeen.getOrDefault(id, 0L);
    }

    private void updateLastSeen(UUID id, long time) {
        if (time > lastSeen(id)) {
            lastSeen.put(id, time);
            setDirty();
        }
    }

    Set<UUID> members(MinecraftServer server) {
        if (!checkedPlayerSaves) {
            checkedPlayerSaves = true;
            importPlayerSaves(server);
        }
        return players.keySet();
    }

    String label(MinecraftServer server, UUID id) {
        String account = players.get(id);
        if (account != null && !account.isBlank()) return account;
        var cache = server.getProfileCache();
        if (cache != null) {
            var profile = cache.get(id);
            if (profile.isPresent() && !profile.get().getName().isBlank()) {
                account = profile.get().getName();
                if (players.containsKey(id)) remember(id, account);
                return account;
            }
        }
        return id.toString();
    }

    private void importPlayerSaves(MinecraftServer server) {
        var directory = server.getWorldPath(LevelResource.PLAYER_DATA_DIR);
        try (var files = Files.newDirectoryStream(directory, "*.dat")) {
            for (var file : files) {
                String filename = file.getFileName().toString();
                UUID id = parseId(filename.substring(0, filename.length() - 4));
                if (id != null && Files.isRegularFile(file)) {
                    // Stub entries stay visible by UUID until a cached name or a login supplies one.
                    if (!players.containsKey(id)) remember(id, "");
                    if (lastSeen(id) == 0) {
                        try {
                            // A world copy can change the timestamp. A later login supersedes this estimate.
                            updateLastSeen(id, Math.min(Files.getLastModifiedTime(file).toMillis(), System.currentTimeMillis()));
                        } catch (IOException unreadableTimestamp) {
                            // Leave activity unknown and keep the player in the roster.
                        }
                    }
                }
            }
        } catch (NoSuchFileException missing) {
            // A new world may not have any player saves yet.
        } catch (IOException | DirectoryIteratorException failed) {
            LOGGER.warn("Could not read the Questkeeper player roster from {}", directory, failed);
        }
    }

    private static QuestPlayerRoster load(CompoundTag tag, HolderLookup.Provider registries) {
        var roster = new QuestPlayerRoster();
        var records = tag.getCompound("players");
        var activity = tag.getCompound("lastSeen");
        for (String key : records.getAllKeys()) {
            UUID id = parseId(key);
            if (id != null) {
                roster.players.put(id, records.getString(key));
                long time = activity.getLong(key);
                if (time > 0) roster.lastSeen.put(id, time);
            }
        }
        return roster;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var records = new CompoundTag();
        players.forEach((id, account) -> records.putString(id.toString(), account));
        tag.put("players", records);
        var activity = new CompoundTag();
        lastSeen.forEach((id, time) -> activity.putLong(id.toString(), time));
        tag.put("lastSeen", activity);
        return tag;
    }

    private static UUID parseId(String text) {
        if (text.length() != 36) return null;
        try {
            UUID id = UUID.fromString(text);
            return id.toString().equalsIgnoreCase(text) ? id : null;
        } catch (IllegalArgumentException notUuid) {
            return null;
        }
    }
}
