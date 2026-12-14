package dev.solmara.questkeeper.server;

import com.mojang.logging.LogUtils;
import dev.solmara.questkeeper.model.QuestKind;
import dev.solmara.questkeeper.model.QuestMove;
import dev.solmara.questkeeper.model.QuestText;
import dev.solmara.questkeeper.model.QuestView;
import dev.solmara.questkeeper.network.AdminPayloads;
import dev.solmara.questkeeper.network.QuestPayloads;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

public final class QuestServer {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String UNAVAILABLE = "Quest data is unavailable. Ask an administrator to check the server log.";
    private static final String SAVE_FAILED = "Quest data could not be saved. Ask an administrator to check the server log.";
    private static MinecraftServer activeServer;
    private static QuestService activeQuests;
    private static final Map<UUID, RequestWindow> REQUESTS = new HashMap<>();

    private QuestServer() {}

    public static void register() {
        var bus = NeoForge.EVENT_BUS;
        bus.addListener(QuestCommands::register);
        bus.addListener(QuestServer::start);
        bus.addListener(QuestServer::stop);
        bus.addListener(QuestServer::login);
        bus.addListener(QuestServer::logout);
    }

    private static void start(ServerAboutToStartEvent event) {
        activeServer = event.getServer();
        activeQuests = null;
        REQUESTS.clear();
        Path file = activeServer.getWorldPath(LevelResource.ROOT).resolve("data/questkeeper.json");
        try {
            activeQuests = new QuestService(new QuestStore(file));
        } catch (IOException failure) {
            LOGGER.error("Cannot load Questkeeper data at {}. Quest operations are disabled for this world session.",
                    file, failure);
        }
    }

    private static void stop(ServerStoppedEvent event) {
        if (event.getServer() == activeServer) {
            activeServer = null;
            activeQuests = null;
            REQUESTS.clear();
        }
    }

    private static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            QuestPlayerRoster.get(player.getServer()).seen(player.getUUID(), player.getGameProfile().getName());
            sendJournal(player, false);
        }
    }

    private static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            QuestPlayerRoster.get(player.getServer()).seen(player.getUUID(), player.getGameProfile().getName());
            REQUESTS.remove(player.getUUID());
        }
    }

    static QuestService service(MinecraftServer server) {
        if (activeServer != server || activeQuests == null) {
            throw new IllegalStateException(UNAVAILABLE);
        }
        return activeQuests;
    }

    static void sendJournal(ServerPlayer player, boolean open) {
        if (activeServer != player.getServer() || activeQuests == null) {
            if (open) {
                sendSnapshot(player, List.of(), true);
            }
            reply(player, QuestPayloads.Action.SYNC, UNAVAILABLE);
            return;
        }
        sendSnapshot(player, activeQuests.journal(player.getUUID()), open);
    }

    private static void sendSnapshot(ServerPlayer player, List<QuestView> journal, boolean open) {
        int batch = QuestPayloads.SNAPSHOT_BATCH;
        for (int from = 0; from < Math.max(journal.size(), 1); from += batch) {
            int to = Math.min(from + batch, journal.size());
            boolean last = to == journal.size();
            PacketDistributor.sendToPlayer(player,
                    new QuestPayloads.Snapshot(from == 0, last, last && open, journal.subList(from, to)));
        }
    }

    public static void request(ServerPlayer player, QuestPayloads.Request request) {
        if (!connected(player)) {
            return;
        }
        if (!REQUESTS.computeIfAbsent(player.getUUID(), id -> new RequestWindow()).allow()) {
            reply(player, request.action(), "Too many quest requests. Try again in a moment.");
            return;
        }
        if (request.action() == QuestPayloads.Action.SYNC) {
            sendJournal(player, false);
            return;
        }
        UUID actor = player.getUUID();
        try {
            QuestService quests = service(player.getServer());
            QuestDefinition quest = switch (request.action()) {
                case CREATE -> quests.createPersonal(actor, new QuestText(request.title(), request.description()));
                case EDIT -> quests.editPersonal(actor, request.id(), new QuestText(request.title(), request.description()));
                case DELETE -> quests.removePersonal(actor, request.id());
                case COMPLETE -> quests.setCompleted(actor, request.id(), request.completed());
                case REORDER -> quests.reorderPlayer(actor, request.move());
                case SYNC -> throw new AssertionError("Handled before mutation");
            };
            if (request.action() == QuestPayloads.Action.REORDER) {
                publishOrder(player.getServer(), quest, request.move());
            } else {
                sendChange(player, quests, quest, request.action() == QuestPayloads.Action.DELETE);
            }
            reply(player, request.action(), "");
        } catch (IllegalArgumentException | IllegalStateException invalid) {
            reply(player, request.action(), invalid.getMessage());
        } catch (IOException failure) {
            reply(player, request.action(), saveFailure(failure));
        }
    }

    static void openAdmin(ServerPlayer player) {
        if (connected(player) && player.hasPermissions(QuestCommands.ADMIN_LEVEL)) {
            PacketDistributor.sendToPlayer(player, AdminPayloads.Response.message(0, ""));
        }
    }

    public static void requestAdmin(ServerPlayer player, AdminPayloads.Request request) {
        if (!connected(player) || request.ticket() == 0) {
            return;
        }
        AdminPayloads.Response response;
        if (!REQUESTS.computeIfAbsent(player.getUUID(), id -> new RequestWindow()).allow()) {
            response = AdminPayloads.Response.message(request.ticket(), "Too many quest requests. Try again in a moment.");
        } else if (!player.hasPermissions(QuestCommands.ADMIN_LEVEL)) {
            response = AdminPayloads.Response.message(request.ticket(), "Questkeeper administration requires permission level 2.");
        } else {
            try {
                response = QuestAdministration.handle(player, service(player.getServer()), request);
            } catch (IllegalArgumentException | IllegalStateException invalid) {
                response = AdminPayloads.Response.message(request.ticket(), invalid.getMessage());
            } catch (IOException failure) {
                response = AdminPayloads.Response.message(request.ticket(), saveFailure(failure));
            }
        }
        PacketDistributor.sendToPlayer(player, response);
    }

    private static boolean connected(ServerPlayer player) {
        return activeServer != null && activeServer == player.getServer()
                && activeServer.getPlayerList().getPlayer(player.getUUID()) == player;
    }

    static void publish(MinecraftServer server, QuestDefinition quest, boolean removed) {
        QuestService quests = service(server);
        if (quest.kind() == QuestKind.GLOBAL) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                sendChange(player, quests, quest, removed);
            }
        } else {
            ServerPlayer recipient = server.getPlayerList().getPlayer(quest.recipient());
            if (recipient != null) {
                sendChange(recipient, quests, quest, removed);
            }
        }
    }

    static void publishOrder(MinecraftServer server, QuestDefinition quest, QuestMove move) {
        var packet = new QuestPayloads.Reordered(move);
        if (quest.kind() == QuestKind.GLOBAL) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                PacketDistributor.sendToPlayer(player, packet);
            }
        } else {
            ServerPlayer recipient = server.getPlayerList().getPlayer(quest.recipient());
            if (recipient != null) {
                PacketDistributor.sendToPlayer(recipient, packet);
            }
        }
    }

    private static void sendChange(ServerPlayer player, QuestService quests, QuestDefinition quest, boolean removed) {
        QuestView view = removed ? null : quests.view(quest, player.getUUID());
        PacketDistributor.sendToPlayer(player, new QuestPayloads.Change(quest.id(), view));
    }

    private static void reply(ServerPlayer player, QuestPayloads.Action action, String error) {
        PacketDistributor.sendToPlayer(player, new QuestPayloads.Reply(action, error));
    }

    static String saveFailure(IOException failure) {
        LOGGER.error("Could not save Questkeeper data", failure);
        return SAVE_FAILED;
    }

    private static final class RequestWindow {
        private long started = System.nanoTime();
        private int count;

        boolean allow() {
            long now = System.nanoTime();
            if (now - started >= TimeUnit.SECONDS.toNanos(1)) {
                started = now;
                count = 0;
            }
            if (count >= 12) {
                return false;
            }
            count++;
            return true;
        }
    }
}
