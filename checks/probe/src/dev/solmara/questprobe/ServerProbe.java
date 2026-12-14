package dev.solmara.questprobe;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.solmara.questkeeper.model.QuestKind;
import dev.solmara.questkeeper.model.QuestMove;
import dev.solmara.questkeeper.model.QuestText;
import dev.solmara.questkeeper.model.QuestView;
import dev.solmara.questkeeper.network.AdminPayloads;
import dev.solmara.questkeeper.network.QuestPayloads;
import dev.solmara.questkeeper.network.QuestPayloads.Action;
import dev.solmara.questkeeper.network.QuestPayloads.Change;
import dev.solmara.questkeeper.network.QuestPayloads.Reply;
import dev.solmara.questkeeper.network.QuestPayloads.Request;
import dev.solmara.questkeeper.network.QuestPayloads.Snapshot;
import dev.solmara.questkeeper.server.QuestServer;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.connection.ConnectionType;

import java.nio.file.Files;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Mod(value = "questkeeperprobe", dist = Dist.DEDICATED_SERVER)
public final class ServerProbe {
    private static final UUID ALICE = UUID.fromString("6e1ca034-0180-42ba-84b4-191127a16b20");
    private static final UUID BOB = UUID.fromString("d63b7165-c889-4c70-8b2a-aa6766733cab");
    private static final UUID OFFLINE = UUID.fromString("785a900f-aa77-4bd0-8c85-33fa2b590fa1");
    private static final UUID LEGACY_PLAYER = UUID.fromString("bcd0919f-ab47-4810-ab48-4f4ce1dd7cb2");
    private static final UUID UNNAMED_PLAYER = UUID.fromString("abc10b73-d311-4d81-827b-ab929d1f0001");
    private static final UUID JOINED_ONLY = UUID.fromString("57f1981c-d963-4c09-9c70-4e51d9737042");
    private static final Map<UUID, String> DISPLAY_NAMES = new java.util.HashMap<>();
    private TimedProbe timed;

    public ServerProbe() {
        NeoForge.EVENT_BUS.addListener(this::started);
        NeoForge.EVENT_BUS.addListener(this::tick);
    }

    private void started(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        List<Peer> peers = new ArrayList<>();
        int soakSeconds = Integer.getInteger("questprobe.soakSeconds", 0);
        if (soakSeconds > 0) {
            timed = new TimedProbe(server, peers, soakSeconds);
            return;
        }
        try {
            Peer alice = connect(server, ALICE, "Alice", peers);
            Peer bob = connect(server, BOB, "Bob", peers);
            if (Boolean.getBoolean("questprobe.corrupt")) {
                corrupt(server, alice);
            } else if (Boolean.getBoolean("questprobe.restart")) {
                restart(server, alice, bob);
            } else {
                first(server, alice, bob, peers);
            }
            System.out.println("QUESTKEEPER_DEDICATED_PASSED");
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.out.println("QUESTKEEPER_DEDICATED_FAILED");
        } finally {
            stop(server, peers);
        }
    }

    private void tick(ServerTickEvent.Post event) {
        if (timed == null) return;
        try {
            if (!timed.tick()) return;
            System.out.println("QUESTKEEPER_DEDICATED_PASSED");
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.out.println("QUESTKEEPER_DEDICATED_FAILED");
        }
        TimedProbe done = timed;
        timed = null;
        stop(done.server, done.peers);
    }

    private static void stop(MinecraftServer server, List<Peer> peers) {
        for (Peer peer : List.copyOf(peers)) {
            try {
                disconnect(server, peer, peers);
            } catch (ReflectiveOperationException failure) {
                failure.printStackTrace();
            }
        }
        server.halt(false);
    }

    private static final class TimedProbe {
        private static final int PEERS_PER_ROUND = 12;

        private final MinecraftServer server;
        private final List<Peer> peers;
        private final long interval;
        private final long start = System.nanoTime();
        private long previousTick = start;
        private long maxTickGap;
        private long cycleStart = start;
        private int cycles;
        private UUID global;

        TimedProbe(MinecraftServer server, List<Peer> peers, int seconds) {
            this.server = server;
            this.peers = peers;
            this.interval = TimeUnit.SECONDS.toNanos(seconds);
        }

        boolean tick() throws Exception {
            long now = System.nanoTime();
            maxTickGap = Math.max(maxTickGap, now - previousTick);
            previousTick = now;
            if (now - start >= interval) {
                System.out.printf("PASS Dedicated soak %ds, %d player-rounds, %d max observed tick-gap ms%n",
                        TimeUnit.NANOSECONDS.toSeconds(now - start), cycles * PEERS_PER_ROUND,
                        TimeUnit.NANOSECONDS.toMillis(maxTickGap));
                return true;
            }
            if (now - cycleStart >= TimeUnit.SECONDS.toNanos(2)) {
                cycleStart = now;
                cycle();
                if (++cycles % 15 == 0) {
                    System.out.printf("PASS Dedicated soak progress %ds, %d player-rounds%n",
                            TimeUnit.NANOSECONDS.toSeconds(now - start), cycles * PEERS_PER_ROUND);
                }
            }
            return false;
        }

        private void cycle() throws Exception {
            // These are simulated packet sinks. Keep them out of vanilla's tick processing.
            for (int i = 0; i < PEERS_PER_ROUND; i++) {
                connect(server, new UUID(0x71CD, i + 1), "TimedPeer" + i, peers);
            }
            if (global == null) {
                if (command(server, "admin global milestone TimedMilestone") != 1) {
                    throw new AssertionError("Could not publish timed global");
                }
                global = peers.getFirst().last(Change.class).id();
            } else {
                for (int i = 0; i < peers.size(); i++) {
                    var entries = peers.get(i).last(Snapshot.class).quests();
                    boolean completedLastRound = (i + cycles - 1) % 2 == 0;
                    if (entries.size() != 1 || !entries.getFirst().id().equals(global)
                            || entries.getFirst().completed() != completedLastRound) {
                        throw new AssertionError("Reconnect lost progress from the previous round for peer " + i);
                    }
                }
            }
            for (int i = 0; i < peers.size(); i++) {
                Peer peer = peers.get(i);
                boolean completed = (i + cycles) % 2 == 0;
                peer.clear();
                QuestServer.request(peer.player, Request.complete(global, completed));
                if (!peer.last(Reply.class).error().isEmpty() || peer.last(Change.class).view().completed() != completed) {
                    throw new AssertionError("Completion failed for peer " + i);
                }
                QuestServer.request(peer.player, Request.sync());
                var views = peer.last(Snapshot.class).quests();
                if (views.size() != 1 || !views.getFirst().id().equals(global)
                        || views.getFirst().completed() != completed) {
                    throw new AssertionError("Wrong result from a repeated snapshot for peer " + i);
                }
            }
            for (Peer peer : List.copyOf(peers)) disconnect(server, peer, peers);
        }
    }

    private static void first(MinecraftServer server, Peer alice, Peer bob, List<Peer> peers) throws Exception {
        check(alice.snapshot().isEmpty() && bob.snapshot().isEmpty(), "Empty journal snapshots on login");
        var dispatcher = server.getCommands().getDispatcher();
        try {
            dispatcher.execute("questkeeper admin list", alice.player.createCommandSourceStack().withPermission(0));
            throw new AssertionError("Non-OP command accepted");
        } catch (CommandSyntaxException expected) {
            check(true, "Non-OP cannot access admin commands");
        }
        try {
            dispatcher.execute("questkeeper admin list", alice.player.createCommandSourceStack().withPermission(1));
            throw new AssertionError("Permission level 1 could access admin list");
        } catch (CommandSyntaxException expected) {
            check(true, "Permission level 1 cannot access admin list");
        }
        check(dispatcher.execute("questkeeper admin list", alice.player.createCommandSourceStack().withPermission(2)) == 1,
                "Permission level 2 can access admin list");
        check(dispatcher.execute("questkeeper", alice.player.createCommandSourceStack()) == 1
                && alice.last(Snapshot.class).openJournal(), "Player fallback command sends an open-journal snapshot");
        check(command(server, "admin assign NoSuchAccount Test") == 0, "Unknown offline name rejected");
        check(command(server, "admin global add \"" + "x".repeat(101) + "\"") == 0, "Overlong admin title rejected");
        commandCompletion(server, alice, bob);

        alice.request(new Request(Action.CREATE, null, "Private quest", "Private description", false), true);
        UUID personal = alice.last(Change.class).id();
        bob.clear();
        bob.request(new Request(Action.EDIT, personal, "Forged edit", "", false), false);
        bob.request(Request.complete(personal, true), false);
        alice.request(Request.complete(UUID.randomUUID(), true), false);
        alice.request(new Request(Action.CREATE, null, "  ", "", false), false);
        alice.request(Request.complete(personal, true), true);
        check(alice.last(Change.class).view().completed(), "Authenticated request completes personal quest");
        check(bob.packets.stream().noneMatch(Change.class::isInstance), "Private deltas never reach other players");
        check(command(server, "admin assign Alice \"Assigned quest\" \"Assigned description\"") == 1,
                "OP can assign a quest by connected account");
        UUID assigned = alice.last(Change.class).id();
        alice.request(new Request(Action.EDIT, assigned, "Forbidden", "", false), false);
        alice.request(Request.delete(assigned), false);
        alice.request(Request.complete(assigned, true), true);
        check(command(server, "admin status " + assigned) == 1, "Admin assignment status command");
        check(command(server, "admin status " + assigned + " 2") == 0, "Invalid assignment status page rejected");
        check(command(server, "admin status " + assigned + " player " + BOB) == 0,
                "Assignment status rejects a different recipient");
        check(command(server, "admin edit " + assigned + " \"Updated assignment\"") == 1
                && alice.last(Change.class).view().title().equals("Updated assignment")
                && alice.last(Change.class).view().completed(), "Assigned edit reaches only the recipient with progress intact");
        check(bob.packets.stream().noneMatch(Change.class::isInstance), "Assigned deltas stay private");

        check(command(server, "admin global add \"Global quest\" \"Global description\"") == 1,
                "OP can publish a global quest");
        UUID global = alice.last(Change.class).id();
        check(bob.last(Change.class).id().equals(global), "Global definition reaches both players");
        bob.clear();
        alice.request(Request.complete(global, true), false);
        check(bob.packets.isEmpty(), "Player global completion is rejected without a broadcast");
        check(command(server, "admin complete " + global) == 1
                        && bob.last(Change.class).view().sharedCompleted() && !bob.last(Change.class).view().completed(),
                "Admin completes the normal global for both players without creating personal progress");
        check(command(server, "admin status " + global + " player " + ALICE) == 0,
                "Normal globals have no individual status");
        check(command(server, "admin status " + global + " 2") == 0, "Out-of-range global status page rejected");
        check(command(server, "admin assign " + OFFLINE + " \"Offline assignment\"") == 1, "Offline UUID assignment");
        Peer newcomer = connect(server, OFFLINE, "Newcomer", peers);
        check(newcomer.snapshot().size() == 2
                        && newcomer.snapshot().stream().anyMatch(quest -> quest.id().equals(global) && quest.sharedCompleted())
                        && newcomer.snapshot().stream().noneMatch(QuestView::completed),
                "New player receives the shared global status and their own offline assignment");
        disconnect(server, alice, peers);
        Peer renamed = connect(server, ALICE, "RenamedAlice", peers);
        check(renamed.snapshot().size() == 3 && renamed.snapshot().stream().allMatch(QuestView::finished),
                "Rejoining under a different username preserves UUID-owned quests and progress");
        snapshotBatches(server, renamed);
        alice.clear();
        renamed.clear();
        QuestServer.request(alice.player, Request.complete(personal, false));
        check(alice.packets.isEmpty() && renamed.packets.isEmpty(), "Disconnected peer cannot mutate the reopened session");
        floodWindow(newcomer, bob);
        adminPanel(server, renamed, bob, peers, personal, assigned, global);
        roster(server, peers);
        codecChecks(server);
    }

    private static void roster(MinecraftServer server, List<Peer> peers) throws Exception {
        var directory = server.getWorldPath(LevelResource.PLAYER_DATA_DIR);
        Files.createDirectories(directory);
        for (UUID id : List.of(LEGACY_PLAYER, UNNAMED_PLAYER)) {
            NbtIo.writeCompressed(new CompoundTag(), directory.resolve(id + ".dat"));
        }
        Files.setLastModifiedTime(directory.resolve(LEGACY_PLAYER + ".dat"),
                FileTime.fromMillis(System.currentTimeMillis() - Duration.ofDays(31).toMillis()));
        Files.setLastModifiedTime(directory.resolve(UNNAMED_PLAYER + ".dat"),
                FileTime.fromMillis(System.currentTimeMillis() - Duration.ofDays(7).toMillis()));
        server.getProfileCache().add(new GameProfile(LEGACY_PLAYER, "LegacyGuest"));
        server.getProfileCache().add(new GameProfile(UUID.randomUUID(), "OtherWorld"));
        Peer gm = connect(server, UUID.randomUUID(), "RosterAdmin", peers);
        check(!admin(gm, rosterRequest(1, "")).error().isEmpty(), "Roster requires admin permission");
        server.getPlayerList().op(gm.player.getGameProfile());
        var rows = admin(gm, rosterRequest(2, "")).players();
        check(hasPlayer(rows, LEGACY_PLAYER, "LegacyGuest")
                        && hasPlayer(rows, UNNAMED_PLAYER, UNNAMED_PLAYER.toString())
                        && rows.stream().noneMatch(entry -> entry.label().equals("OtherWorld")),
                "Roster imports world player saves by cached name or UUID and excludes unrelated cache entries");
        check(hasPlayer(admin(gm, rosterRequest(3, "legacyguest")).players(), LEGACY_PLAYER, "LegacyGuest"),
                "Previously offline players can be searched by name");
        Peer visitor = connect(server, JOINED_ONLY, "FirstVisit", peers);
        disconnect(server, visitor, peers);
        check(hasPlayer(admin(gm, rosterRequest(4, "firstvisit")).players(), JOINED_ONLY, "FirstVisit"),
                "A player who joins and logs out without quests stays in the roster");
        Peer renamed = connect(server, JOINED_ONLY, "RenamedGuest", peers);
        disconnect(server, renamed, peers);
        check(hasPlayer(admin(gm, rosterRequest(5, "guest")).players(), JOINED_ONLY, "RenamedGuest")
                        && admin(gm, rosterRequest(6, "firstvisit")).players().isEmpty(),
                "A returning player's account name updates without a duplicate");
        var sorted = admin(gm, rosterRequest(7, "", new AdminPayloads.PlayerOptions(AdminPayloads.PlayerSort.LAST_SEEN, false))).players();
        int firstOffline = (int) sorted.stream().takeWhile(AdminPayloads.PlayerRow::online).count();
        check(firstOffline > 0 && sorted.get(firstOffline).id().equals(JOINED_ONLY)
                        && sorted.getLast().id().equals(LEGACY_PLAYER), "Last seen places online players first and orders offline activity");
        var recent = new AdminPayloads.PlayerOptions(AdminPayloads.PlayerSort.NAME, true);
        check(admin(gm, rosterRequest(8, "legacyguest", recent)).players().isEmpty()
                        && hasPlayer(admin(gm, rosterRequest(9, UNNAMED_PLAYER.toString(), recent)).players(),
                                UNNAMED_PLAYER, UNNAMED_PLAYER.toString()),
                "30-day filter excludes older visits and works with UUID search");
        UUID noActivity = UUID.randomUUID();
        check(!admin(gm, rosterRequest(10, noActivity.toString())).players().isEmpty()
                        && admin(gm, rosterRequest(11, noActivity.toString(), recent)).players().isEmpty(),
                "An activity date is required for offline players in the recent filter");
    }

    private static AdminPayloads.Request rosterRequest(int ticket, String query) {
        return rosterRequest(ticket, query, AdminPayloads.PlayerOptions.DEFAULT);
    }

    private static AdminPayloads.Request rosterRequest(int ticket, String query, AdminPayloads.PlayerOptions options) {
        return new AdminPayloads.Request(ticket, AdminPayloads.Action.PLAYERS, QuestKind.PERSONAL, null, null, 1,
                query, "", "", null, options);
    }

    private static boolean hasPlayer(List<AdminPayloads.PlayerRow> rows, UUID id, String label) {
        return rows.stream().anyMatch(row -> id.equals(row.id()) && label.equals(row.label()));
    }

    private static void adminPanel(MinecraftServer server, Peer alice, Peer bob, List<Peer> peers,
                                   UUID personal, UUID assigned, UUID global) throws Exception {
        Peer gm = connect(server, UUID.randomUUID(), "QuestAdmin", peers);
        Peer ordinary = connect(server, UUID.randomUUID(), "NonOperator", peers);
        var profile = new AdminPayloads.Request(1, AdminPayloads.Action.QUESTS, QuestKind.PERSONAL, ALICE, null, 1,
                "", "", "");
        var edit = new AdminPayloads.Request(2, AdminPayloads.Action.EDIT, QuestKind.PERSONAL, ALICE, personal, 1,
                "", "Reviewed private quest", "- **Bold**");
        check(admin(ordinary, profile).quests().isEmpty() && !admin(ordinary, edit).error().isEmpty(),
                "Non-OP admin packets reveal no private quest and cannot edit it");
        server.getPlayerList().op(gm.player.getGameProfile());
        check(admin(gm, profile).quests().getFirst().id().equals(personal), "Admin can read a personal profile");
        bob.clear();
        alice.clear();
        check(admin(gm, edit).error().isEmpty() && alice.last(Change.class).view().title().equals("Reviewed private quest")
                        && alice.last(Change.class).view().completed()
                        && bob.packets.stream().noneMatch(Change.class::isInstance),
                "Admin profile edit preserves completion and publishes only to its owner");
        check(admin(gm, new AdminPayloads.Request(3, AdminPayloads.Action.REMOVE, QuestKind.ASSIGNED,
                        BOB, assigned, 1, "", "", "")).error().contains("unavailable"),
                "A mismatched profile cannot remove an assignment");
        var globals = admin(gm, new AdminPayloads.Request(4, AdminPayloads.Action.QUESTS, QuestKind.GLOBAL,
                null, null, 1, "", "", ""));
        check(globals.quests().stream().anyMatch(row -> row.id().equals(global)
                        && row.sharedCompleted() && !row.completed()),
                "Admin global view shows one shared status");
        check(!admin(ordinary, new AdminPayloads.Request(8, AdminPayloads.Action.REOPEN, QuestKind.GLOBAL,
                        null, global, 1, "", "", "")).error().isEmpty(),
                "Non-OP cannot reopen a normal global");
        check(admin(gm, new AdminPayloads.Request(9, AdminPayloads.Action.REOPEN, QuestKind.GLOBAL,
                        null, global, 1, "", "", "")).error().isEmpty()
                        && !alice.last(Change.class).view().finished() && !bob.last(Change.class).view().finished(),
                "Admins can reopen a normal global from the admin panel");
        check(command(server, "admin complete " + global) == 1, "Restore shared global completion for restart");
        check(command(server, "admin global milestone \"Find the Cure\"") == 1,
                "Admin can create an admin-controlled milestone by command");
        UUID milestone = alice.last(Change.class).id();
        check(!admin(ordinary, new AdminPayloads.Request(5, AdminPayloads.Action.COMPLETE, QuestKind.GLOBAL,
                        null, milestone, 1, "", "", "")).error().isEmpty(),
                "Non-OP admin packet cannot complete a milestone");
        bob.clear();
        ordinary.request(Request.complete(milestone, true), true);
        check(ordinary.last(Change.class).view().completed() && !ordinary.last(Change.class).view().sharedCompleted()
                        && bob.packets.isEmpty(), "Player milestone checkmark is personal");
        check(command(server, "admin status \"Find the Cure\"") == 1
                        && suggestions(server, "questkeeper admin edit Find").contains("\"Find the Cure\""),
                "Milestone status and completion suggestions accept a readable title");
        check(command(server, "admin global add \"Find the Cure\"") == 1, "Duplicate titles remain valid");
        UUID duplicate = alice.last(Change.class).id();
        check(command(server, "admin remove \"Find the Cure\"") == 0
                        && command(server, "admin remove " + duplicate.toString().substring(0, 8)) == 1,
                "Ambiguous titles are refused and short IDs identify the correct entry");
        check(admin(gm, new AdminPayloads.Request(6, AdminPayloads.Action.COMPLETE, QuestKind.GLOBAL,
                        null, milestone, 1, "", "", "")).error().isEmpty()
                        && alice.last(Change.class).view().sharedCompleted() && bob.last(Change.class).view().sharedCompleted(),
                "Completing a milestone publishes the same status to both players");
        check(command(server, "admin reopen \"Find the Cure\"") == 1
                        && !alice.last(Change.class).view().finished() && !bob.last(Change.class).view().finished()
                        && ordinary.last(Change.class).view().completed() && !ordinary.last(Change.class).view().sharedCompleted(),
                "Reopening a milestone by title updates both players");
        check(command(server, "admin remove " + milestone) == 1, "Temporary milestone removed");
        var foreignSlot = new QuestMove(personal, assigned, true);
        ordinary.request(Request.reorder(foreignSlot), false);
        check(!admin(ordinary, new AdminPayloads.Request(11, AdminPayloads.Action.REORDER, QuestKind.GLOBAL, null,
                        null, 1, "", "", "", foreignSlot)).error().isEmpty(),
                "Ordinary client cannot use an admin reorder request");
        check(command(server, "admin assign RenamedAlice \"Second assignment\"") == 1, "Created reorder fixture");
        UUID second = alice.last(Change.class).id();
        QuestMove assignedMove = new QuestMove(second, assigned, false);
        bob.clear();
        alice.request(Request.reorder(assignedMove), true);
        check(alice.last(QuestPayloads.Reordered.class).move().equals(assignedMove) && bob.packets.isEmpty(),
                "Player move of their assigned quest goes only to that player");
        check(admin(gm, new AdminPayloads.Request(12, AdminPayloads.Action.REORDER, QuestKind.ASSIGNED, ALICE, null,
                        1, "", "", "", new QuestMove(second, assigned, true))).error().isEmpty()
                        && alice.last(QuestPayloads.Reordered.class).move().after() && bob.packets.isEmpty(),
                "Admin can reorder another player's assignment without publishing it to other players");
        check(command(server, "admin global add \"Second global\"") == 1, "Created shared order fixture");
        UUID anotherGlobal = alice.last(Change.class).id();
        QuestMove globalMove = new QuestMove(anotherGlobal, global, false);
        ordinary.request(Request.reorder(globalMove), false);
        check(admin(gm, new AdminPayloads.Request(13, AdminPayloads.Action.REORDER, QuestKind.GLOBAL, null, null,
                        1, "", "", "", globalMove)).error().isEmpty()
                        && alice.last(QuestPayloads.Reordered.class).move().equals(globalMove)
                        && bob.last(QuestPayloads.Reordered.class).move().equals(globalMove),
                "An admin's shared reorder is published to both players");
        check(command(server, "admin remove " + second) == 1 && command(server, "admin remove " + anotherGlobal) == 1,
                "Temporary order fixtures removed");
    }

    private static AdminPayloads.Response admin(Peer peer, AdminPayloads.Request request) {
        QuestServer.requestAdmin(peer.player, request);
        return peer.last(AdminPayloads.Response.class);
    }

    private static void commandCompletion(MinecraftServer server, Peer alice, Peer bob) throws Exception {
        String assign = "questkeeper admin assign ";
        var source = server.createCommandSourceStack();
        var dispatcher = server.getCommands().getDispatcher();
        check(dispatcher.getCompletionSuggestions(dispatcher.parse(assign, alice.player.createCommandSourceStack()
                .withPermission(0))).join().isEmpty(), "Questkeeper suggestions respect admin permissions");
        check(suggestions(server, assign + "al").equals(List.of("Alice")), "Player account completion matches case-insensitively");

        DISPLAY_NAMES.put(ALICE, "Harbor Keeper");
        DISPLAY_NAMES.put(BOB, "Watch Captain");
        check(suggestions(server, assign + "Harb").contains("\"Harbor Keeper\""), "Spaces in nicknames are quoted by completion");
        check(suggestions(server, assign + "\"harb").contains("\"Harbor Keeper\""), "Quoted nickname prefix completion");
        check(command(server, "admin assign \"Harbor Keeper\" \"Find the \\\"lost\\\" letter\" \"Return to the harbor.\"") == 1
                        && alice.last(Change.class).view().title().equals("Find the \"lost\" letter")
                        && alice.last(Change.class).view().description().equals("Return to the harbor."),
                "Quoted nickname, title, escaped quotes and description map to the right account");
        UUID entry = alice.last(Change.class).id();
        check(suggestions(server, "questkeeper admin edit Find").contains(entry.toString())
                        && suggestions(server, "questkeeper admin status ").contains(entry.toString())
                        && suggestions(server, "questkeeper admin remove ").contains(entry.toString()),
                "Managed quest IDs complete across edit, status and remove");
        check(suggestions(server, "questkeeper admin status " + entry + " player harb").contains("\"Harbor Keeper\"")
                        && command(server, "admin status " + entry + " player \"Harbor Keeper\"") == 1,
                "Status uses the same nickname lookup and completion");
        check(suggestions(server, assign + "Alice ").contains("\"")
                        && suggestions(server, "questkeeper admin global add ").contains("\"")
                        && suggestions(server, "questkeeper admin edit " + entry + " \"Changed title\" ").contains("\""),
                "Title and description prompt for a quote across admin commands");
        check(command(server, "admin edit " + entry + " \"Changed title\" \"\"") == 1
                        && alice.last(Change.class).view().title().equals("Changed title")
                        && alice.last(Change.class).view().description().isEmpty(),
                "Quoted edit supports an explicitly empty description");
        DISPLAY_NAMES.put(BOB, "Harbor Keeper");
        check(suggestions(server, assign + "Harb").containsAll(List.of("Alice", "Bob"))
                        && !suggestions(server, assign + "Harb").contains("\"Harbor Keeper\"")
                        && command(server, "admin assign \"Harbor Keeper\" \"Must reject\"") == 0,
                "Duplicate nicknames offer account names and cannot misassign a quest");
        DISPLAY_NAMES.put(BOB, "Alice");
        var collision = dispatcher.getCompletionSuggestions(dispatcher.parse(assign + "ali", source)).join().getList();
        check(collision.stream().anyMatch(suggestion -> suggestion.getText().equals("Bob"))
                        && command(server, "admin status " + entry + " player Alice") == 1,
                "An exact account name keeps priority over a matching nickname");
        DISPLAY_NAMES.clear();
        check(command(server, "admin remove " + entry) == 1, "Removed the temporary command audit quest");
        alice.clear();
        bob.clear();
    }

    private static List<String> suggestions(MinecraftServer server, String input) {
        var dispatcher = server.getCommands().getDispatcher();
        return dispatcher.getCompletionSuggestions(dispatcher.parse(input, server.createCommandSourceStack())).join()
                .getList().stream().map(com.mojang.brigadier.suggestion.Suggestion::getText).toList();
    }

    private static void corrupt(MinecraftServer server, Peer alice) throws Exception {
        check(alice.last(Reply.class).action() == Action.SYNC && !alice.last(Reply.class).error().isEmpty(),
                "Player receives a sync error when the world save is unusable");
        alice.clear();
        check(server.getCommands().getDispatcher().execute("questkeeper", alice.player.createCommandSourceStack()) == 1
                && alice.last(Snapshot.class).openJournal() && !alice.last(Reply.class).error().isEmpty(),
                "Fallback opens the journal with a clear error on an unreadable save");
        alice.request(Request.create(new QuestText("Should not be saved", "")), false);
        check(command(server, "admin global add ShouldNotWrite") == 0,
                "Admin writes are disabled until a valid save is available");
    }

    private static void floodWindow(Peer peer, Peer other) {
        peer.clear();
        other.clear();
        for (int i = 0; i < 13; i++) {
            QuestServer.request(peer.player, Request.sync());
        }
        check(peer.packets.stream().filter(Snapshot.class::isInstance).count() == 12
                        && peer.last(Reply.class).error().contains("Too many"),
                "Rate limit accepts twelve requests then provides a retryable error");
        QuestServer.request(other.player, Request.sync());
        check(!other.snapshot().isEmpty(), "Request limit is independent by connected player");
    }

    private static void snapshotBatches(MinecraftServer server, Peer peer) throws Exception {
        List<UUID> added = new ArrayList<>();
        for (int i = 0; i < QuestPayloads.SNAPSHOT_BATCH; i++) {
            if (command(server, "admin global add BatchQuest" + i) != 1) {
                throw new AssertionError("Could not seed a multi-batch snapshot");
            }
            added.add(peer.last(Change.class).id());
        }
        check(command(server, "admin list 3") == 1 && command(server, "admin list 4") == 0,
                "Admin list pagination handles the final and first out-of-range pages");
        peer.clear();
        peer.request(Request.sync(), false);
        var snapshots = peer.packets.stream().filter(Snapshot.class::isInstance).map(Snapshot.class::cast).toList();
        check(snapshots.size() == 2 && snapshots.getFirst().first() && snapshots.getLast().last()
                        && snapshots.getFirst().quests().size() == QuestPayloads.SNAPSHOT_BATCH
                        && peer.snapshot().size() == QuestPayloads.SNAPSHOT_BATCH + 3,
                "Large journals are split into ordered bounded batches");
        for (UUID id : added) {
            if (command(server, "admin remove " + id) != 1) {
                throw new AssertionError("Could not clear snapshot fixtures");
            }
        }
    }

    private static void restart(MinecraftServer server, Peer alice, Peer bob) throws Exception {
        check(alice.snapshot().size() == 3 && alice.snapshot().stream().allMatch(QuestView::finished),
                "All quest categories and Alice's progress survive dedicated-server restart");
        check(bob.snapshot().size() == 1 && bob.snapshot().getFirst().sharedCompleted()
                        && !bob.snapshot().getFirst().completed(),
                "Bob receives only the global quest and sees the shared status after restart");
        for (QuestView entry : alice.snapshot()) {
            switch (entry.kind()) {
                case PERSONAL -> alice.request(Request.delete(entry.id()), true);
                case ASSIGNED, GLOBAL -> check(command(server, "admin remove " + entry.id()) == 1,
                        "Administrator can revoke " + entry.kind().label());
            }
            check(alice.last(Change.class).view() == null, "Removal sends a deletion delta");
        }
        check(bob.last(Change.class).view() == null, "Global removal reaches the other player");
        server.getPlayerList().op(alice.player.getGameProfile());
        check(hasPlayer(admin(alice, rosterRequest(20, "renamedguest",
                        new AdminPayloads.PlayerOptions(AdminPayloads.PlayerSort.LAST_SEEN, true))).players(),
                        JOINED_ONLY, "RenamedGuest"),
                "Offline player without quest records or a cached profile remains searchable after restart");
    }

    private static void codecChecks(MinecraftServer server) {
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), server.registryAccess(), ConnectionType.NEOFORGE);
        try {
            var request = new Request(Action.CREATE, null, "Title", "A\nB", false);
            Request.CODEC.encode(buffer, request);
            check(request.equals(Request.CODEC.decode(buffer)) && !buffer.isReadable(), "Bounded client request codec round trip");
            buffer.clear();
            buffer.writeVarInt(Action.CREATE.ordinal());
            buffer.writeUtf("x".repeat(101));
            buffer.writeUtf("");
            try {
                Request.CODEC.decode(buffer);
                throw new AssertionError("Overlong title decoded");
            } catch (DecoderException expected) {
                check(true, "Overlong client payload rejected by decoder");
            }
            buffer.clear();
            buffer.writeVarInt(QuestPayloads.Action.values().length);
            try {
                Request.CODEC.decode(buffer);
                throw new AssertionError("Invalid action decoded");
            } catch (IndexOutOfBoundsException | DecoderException expected) {
                check(true, "Unsupported client action is rejected by decoder");
            }
            UUID id = UUID.fromString("881a7ade-f93b-4d34-a1e9-29fdf67301f6");
            var move = new QuestMove(id, ALICE, true);
            roundTrip(buffer, Request.CODEC, Request.reorder(move));
            roundTrip(buffer, QuestPayloads.Reordered.CODEC, new QuestPayloads.Reordered(move));
            roundTrip(buffer, AdminPayloads.Request.CODEC, new AdminPayloads.Request(20, AdminPayloads.Action.REORDER,
                    QuestKind.GLOBAL, null, null, 1, "", "", "", move));
            String title = "\u6C34".repeat(100);
            String description = new String(Character.toChars(0x1F98A)).repeat(500);
            QuestText maximum = new QuestText(title, description);
            for (Request sample : List.of(Request.sync(), Request.create(maximum), Request.edit(id, maximum),
                    Request.delete(id), Request.complete(id, false), Request.complete(id, true))) {
                roundTrip(buffer, Request.CODEC, sample);
            }
            for (QuestKind kind : QuestKind.values()) {
                for (boolean complete : new boolean[]{false, true}) {
                    var view = new QuestView(id, kind, title, description, complete);
                    roundTrip(buffer, Change.CODEC, new Change(id, view));
                    for (int count : new int[]{0, 1, 19, 20}) {
                        roundTrip(buffer, Snapshot.CODEC, new Snapshot(count != 19, count != 1, count != 1,
                                java.util.Collections.nCopies(count, view)));
                    }
                }
            }
            roundTrip(buffer, Change.CODEC, new Change(id, null));
            roundTrip(buffer, AdminPayloads.Request.CODEC, new AdminPayloads.Request(20, AdminPayloads.Action.EDIT,
                    QuestKind.GLOBAL, null, id, 1, "", title, description));
            var milestone = new QuestView(id, QuestKind.GLOBAL, title, description, true, true, true);
            roundTrip(buffer, AdminPayloads.Response.CODEC, new AdminPayloads.Response(20, 1, 1, "", List.of(),
                    java.util.Collections.nCopies(QuestKind.MAX_PER_LIST, milestone)));
            for (Action action : Action.values()) {
                roundTrip(buffer, Reply.CODEC, new Reply(action, ""));
                roundTrip(buffer, Reply.CODEC, new Reply(action, "e".repeat(256)));
            }
            System.out.println("PASS request, change, snapshot and reply codec matrix with maximum Unicode text");
        } finally {
            buffer.release();
        }
    }

    private static <T> void roundTrip(RegistryFriendlyByteBuf buffer, StreamCodec<RegistryFriendlyByteBuf, T> codec,
                                      T sample) {
        buffer.clear();
        codec.encode(buffer, sample);
        if (!sample.equals(codec.decode(buffer)) || buffer.isReadable()) {
            throw new AssertionError("Codec did not round-trip " + sample.getClass().getSimpleName());
        }
    }

    private static int command(MinecraftServer server, String command) throws Exception {
        return server.getCommands().getDispatcher().execute("questkeeper " + command,
                server.createCommandSourceStack().withPermission(4));
    }

    private static Peer connect(MinecraftServer server, UUID id, String name, List<Peer> peers) throws Exception {
        var profile = new GameProfile(id, name);
        var player = new ServerPlayer(server, server.overworld(), profile, ClientInformation.createDefault()) {
            @Override
            public Component getTabListDisplayName() {
                var name = DISPLAY_NAMES.get(getUUID());
                return name == null ? super.getTabListDisplayName() : Component.literal(name);
            }
        };
        Peer peer = new Peer(player);
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        player.connection = new ServerGamePacketListenerImpl(server, connection, player,
                CommonListenerCookie.createInitial(profile, false)) {
            @Override
            public void send(Packet<?> packet) {
                if (packet instanceof ClientboundCustomPayloadPacket payload) {
                    peer.packets.add(payload.payload());
                }
            }
        };
        players(server).add(player);
        byId(server).put(id, player);
        peers.add(peer);
        NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedInEvent(player));
        return peer;
    }

    private static void disconnect(MinecraftServer server, Peer peer, List<Peer> peers) throws ReflectiveOperationException {
        players(server).remove(peer.player);
        byId(server).remove(peer.player.getUUID());
        NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedOutEvent(peer.player));
        peers.remove(peer);
    }

    @SuppressWarnings("unchecked")
    private static List<ServerPlayer> players(MinecraftServer server) throws ReflectiveOperationException {
        return (List<ServerPlayer>) field(server, "players");
    }

    @SuppressWarnings("unchecked")
    private static Map<UUID, ServerPlayer> byId(MinecraftServer server) throws ReflectiveOperationException {
        return (Map<UUID, ServerPlayer>) field(server, "playersByUUID");
    }

    private static Object field(MinecraftServer server, String name) throws ReflectiveOperationException {
        var field = PlayerList.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(server.getPlayerList());
    }

    private static void check(boolean condition, String name) {
        if (!condition) {
            throw new AssertionError(name);
        }
        System.out.println("PASS " + name);
    }

    private record Peer(ServerPlayer player, List<CustomPacketPayload> packets) {
        Peer(ServerPlayer player) {
            this(player, new ArrayList<>());
        }

        void clear() {
            packets.clear();
        }

        <T> T last(Class<T> type) {
            return packets.reversed().stream().filter(type::isInstance).map(type::cast).findFirst().orElseThrow();
        }

        List<QuestView> snapshot() {
            int begin = -1;
            List<QuestView> views = new ArrayList<>();
            for (int i = 0; i < packets.size(); i++) {
                if (packets.get(i) instanceof Snapshot snap) {
                    if (snap.first()) {
                        begin = i;
                        views.clear();
                    }
                    views.addAll(snap.quests());
                }
            }
            check(begin >= 0, "Snapshot received for " + player.getGameProfile().getName());
            return views;
        }

        void request(Request request, boolean success) {
            QuestServer.request(player, request);
            if (request.action() != Action.SYNC) {
                Reply reply = last(Reply.class);
                check(reply.action() == request.action() && reply.error().isEmpty() == success,
                        "Server " + (success ? "accepts " : "rejects ") + request.action());
            }
        }
    }
}
