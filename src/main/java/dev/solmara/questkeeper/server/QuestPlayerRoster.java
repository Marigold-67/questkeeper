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
    private boolean checkedPlayerSaves;

    static QuestPlayerRoster get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, "questkeeper_roster");
    }

    void remember(UUID id, String account) {
        if (!account.equals(players.put(id, account))) {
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
                if (id != null && !players.containsKey(id) && Files.isRegularFile(file)) {
                    // Stub entries stay visible by UUID until a cached name or a login supplies one.
                    remember(id, "");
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
        for (String key : records.getAllKeys()) {
            UUID id = parseId(key);
            if (id != null) roster.players.put(id, records.getString(key));
        }
        return roster;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var records = new CompoundTag();
        players.forEach((id, account) -> records.putString(id.toString(), account));
        tag.put("players", records);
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
