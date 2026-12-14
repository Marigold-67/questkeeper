package dev.solmara.questkeeper.server;

import dev.solmara.questkeeper.model.QuestKind;
import dev.solmara.questkeeper.model.QuestText;
import dev.solmara.questkeeper.network.AdminPayloads;
import dev.solmara.questkeeper.network.AdminPayloads.Action;
import dev.solmara.questkeeper.network.AdminPayloads.PlayerRow;
import dev.solmara.questkeeper.network.AdminPayloads.PlayerSort;
import dev.solmara.questkeeper.network.AdminPayloads.Request;
import dev.solmara.questkeeper.network.AdminPayloads.Response;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Builds permission-gated pages independently from a player's own journal. */
final class QuestAdministration {
    private static final long RECENT_WINDOW = Duration.ofDays(30).toMillis();
    private static final Comparator<PlayerRow> BY_NAME =
            Comparator.comparing(PlayerRow::label, String.CASE_INSENSITIVE_ORDER).thenComparing(PlayerRow::id);
    private static final Comparator<PlayerRow> BY_ACTIVITY = Comparator.comparing(PlayerRow::online).reversed()
            .thenComparing(Comparator.comparingLong(PlayerRow::lastSeen).reversed()).thenComparing(BY_NAME);
    private QuestAdministration() {}

    static Response handle(ServerPlayer actor, QuestService service, Request request) throws IOException {
        MinecraftServer server = actor.getServer();
        if (request.action() == Action.PLAYERS) {
            return players(server, service, request);
        }
        UUID player = request.player();
        if (request.action() == Action.QUESTS) {
            if (player == null && request.category() != QuestKind.GLOBAL) {
                throw new IllegalArgumentException("Select a player profile first.");
            }
            return quests(service, request);
        }
        if (request.action() == Action.REORDER) {
            QuestDefinition changed = service.reorderAdmin(player, request.category(), request.move());
            QuestServer.publishOrder(server, changed, request.move());
            return Response.message(request.ticket(), "");
        }
        QuestDefinition changed = switch (request.action()) {
            case ASSIGN -> service.createManaged(QuestKind.ASSIGNED, actor.getStringUUID(), requirePlayer(player),
                    text(request));
            case PUBLISH, PUBLISH_MILESTONE -> service.createManaged(QuestKind.GLOBAL, actor.getStringUUID(), null,
                    text(request), request.action() == Action.PUBLISH_MILESTONE);
            case EDIT -> player == null
                    ? service.editManaged(requireGlobal(service, request), request.title(), request.description())
                    : service.editFromProfile(player, requireQuest(request), text(request));
            case REMOVE -> player == null
                    ? service.removeManaged(requireGlobal(service, request))
                    : service.removeFromProfile(player, requireQuest(request));
            case COMPLETE, REOPEN -> service.completeGlobal(requireGlobal(service, request),
                    request.action() == Action.COMPLETE);
            case PLAYERS, QUESTS, REORDER -> throw new AssertionError("Handled before mutation");
        };
        QuestServer.publish(server, changed, request.action() == Action.REMOVE);
        return Response.message(request.ticket(), "");
    }

    private static UUID requireGlobal(QuestService service, Request request) {
        UUID quest = requireQuest(request);
        if (request.player() != null || service.requireManaged(quest).kind() != QuestKind.GLOBAL) {
            throw new IllegalArgumentException("Manage global quests from the Global page.");
        }
        return quest;
    }

    private static UUID requireQuest(Request request) {
        if (request.quest() == null) {
            throw new IllegalArgumentException("Select a quest first.");
        }
        return request.quest();
    }

    private static UUID requirePlayer(UUID player) {
        if (player == null) {
            throw new IllegalArgumentException("Select a player profile first.");
        }
        return player;
    }

    private static QuestText text(Request request) {
        return new QuestText(request.title(), request.description());
    }

    private static Response players(MinecraftServer server, QuestService service, Request request) {
        String query = request.query().strip().toLowerCase(Locale.ROOT);
        var known = new HashSet<>(service.profileOwners());
        var roster = QuestPlayerRoster.get(server);
        known.addAll(roster.members(server));
        long cutoff = System.currentTimeMillis() - RECENT_WINDOW;
        var options = request.playerOptions();
        var matching = new ArrayList<PlayerRow>();
        for (var player : CommandPlayers.online(server)) {
            known.remove(player.id());
            String label = player.nickname() == null ? player.account()
                    : player.account() + " (" + player.nickname() + ")";
            addIfMatching(matching, player.id(), label, roster.lastSeen(player.id()), true, query);
        }
        UUID exact = parseUuid(query);
        if (exact != null && server.getPlayerList().getPlayer(exact) == null) {
            known.add(exact);
        }
        for (UUID id : known) {
            long lastSeen = roster.lastSeen(id);
            if (!options.recentOnly() || lastSeen >= cutoff) {
                addIfMatching(matching, id, roster.label(server, id), lastSeen, false, query);
            }
        }
        matching.sort(options.sort() == PlayerSort.LAST_SEEN ? BY_ACTIVITY : BY_NAME);
        int size = AdminPayloads.PAGE_SIZE;
        int pages = pages(matching.size(), size);
        int page = Math.clamp(request.page(), 1, pages);
        return new Response(request.ticket(), page, pages, "", slice(matching, page, size), List.of());
    }

    private static UUID parseUuid(String query) {
        try {
            UUID id = UUID.fromString(query);
            return id.toString().equals(query) ? id : null;
        } catch (IllegalArgumentException notUuid) {
            return null;
        }
    }

    private static void addIfMatching(List<PlayerRow> matches, UUID id, String label, long lastSeen, boolean online,
                                      String query) {
        if (label.toLowerCase(Locale.ROOT).contains(query) || id.toString().startsWith(query)) {
            int limit = Math.min(label.length(), AdminPayloads.NAME_LIMIT);
            if (limit > 0 && Character.isHighSurrogate(label.charAt(limit - 1))) {
                limit--;
            }
            matches.add(new PlayerRow(id, label.substring(0, limit), lastSeen, online));
        }
    }

    private static Response quests(QuestService service, Request request) {
        UUID player = request.player();
        List<QuestDefinition> records = (player == null ? service.managed() : service.profile(player)).stream()
                .filter(quest -> quest.kind() == request.category()).toList();
        // A category fits in one page at the creation limit, so quests can be dragged across the entire list.
        int size = QuestKind.MAX_PER_LIST;
        int pages = pages(records.size(), size);
        int page = Math.clamp(request.page(), 1, pages);
        var rows = slice(records, page, size).stream().map(quest -> service.view(quest, player)).toList();
        return new Response(request.ticket(), page, pages, "", List.of(), rows);
    }

    private static int pages(int count, int size) {
        return count == 0 ? 1 : (count - 1) / size + 1;
    }

    private static <T> List<T> slice(List<T> list, int page, int size) {
        int from = (page - 1) * size;
        return List.copyOf(list.subList(from, Math.min(from + size, list.size())));
    }
}
