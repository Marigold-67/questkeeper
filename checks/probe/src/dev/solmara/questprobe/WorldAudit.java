package dev.solmara.questprobe;

import dev.solmara.questkeeper.model.QuestText;
import dev.solmara.questkeeper.model.QuestView;
import dev.solmara.questkeeper.network.QuestPayloads;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Collection;
import java.util.List;
import java.util.concurrent.CompletableFuture;

final class WorldAudit {
    private static final String ORIGINAL = "Original world marker";
    private static final String OTHER = "Separate world marker";
    private int step;
    private int ticks;
    private CompletableFuture<?> command;

    boolean tick(Minecraft client) throws Exception {
        if (++ticks > 900) {
            throw new AssertionError("World audit timed out at step " + step + ", screen " + client.screen);
        }
        if (command != null && command.isCompletedExceptionally()) {
            command.join();
        }
        switch (step) {
            case 0 -> {
                if (!ready() || client.screen != null) return false;
                check(quests().isEmpty(), "First isolated world begins with an empty journal");
                PacketDistributor.sendToServer(QuestPayloads.Request.create(new QuestText(ORIGINAL, "Line one\nLine two")));
                next();
            }
            case 1 -> {
                if (quests().isEmpty()) return false;
                check(quests().getFirst().title().equals(ORIGINAL), "First world captures its own quest");
                PacketDistributor.sendToServer(QuestPayloads.Request.complete(quests().getFirst().id(), true));
                next();
            }
            case 2 -> {
                if (!quests().getFirst().completed()) return false;
                command(client, "execute in minecraft:the_nether run tp " + client.player.getScoreboardName() + " 0 90 0");
                next();
            }
            case 3 -> {
                if (client.level.dimension() != Level.NETHER || ticks < 20) return false;
                assertOriginal("Completed quest survives transfer to another dimension");
                command(client, "execute in minecraft:overworld run tp " + client.player.getScoreboardName() + " 0 90 0");
                next();
            }
            case 4 -> {
                if (client.level.dimension() != Level.OVERWORLD || ticks < 20) return false;
                assertOriginal("Quest state survives the return trip to the Overworld");
                command(client, "kill " + client.player.getScoreboardName());
                next();
            }
            case 5 -> {
                if (!(client.screen instanceof DeathScreen) || ticks < 25) return false;
                client.player.respawn();
                client.setScreen(null);
                next();
            }
            case 6 -> {
                if (!client.player.isAlive() || ticks < 20) return false;
                assertOriginal("Death and respawn preserve completed quest state");
                travel(client, "questprobe-other");
                next();
            }
            case 7 -> {
                if (!ready() || client.screen != null) return false;
                check(quests().isEmpty(), "Joining a second world cannot display the first world's quest");
                PacketDistributor.sendToServer(QuestPayloads.Request.create(new QuestText(OTHER, "Independent")));
                next();
            }
            case 8 -> {
                if (quests().isEmpty()) return false;
                check(quests().size() == 1 && quests().getFirst().title().equals(OTHER),
                        "A new quest in the second world stays in that world");
                travel(client, "questprobe");
                next();
            }
            case 9 -> {
                if (!ready() || client.screen != null) return false;
                assertOriginal("Rejoining the first world in the same process restores only its completed quest");
                return true;
            }
            default -> throw new AssertionError("Unknown world audit step " + step);
        }
        return false;
    }

    private static void travel(Minecraft client, String target) throws Exception {
        client.level.disconnect();
        client.disconnect(new TitleScreen());
        check(!ready() && quests().isEmpty(), "Client cache clears on disconnect");
        client.createWorldOpenFlows().openWorld(target, () -> {
            throw new AssertionError("Could not open audit world " + target);
        });
    }

    private void command(Minecraft client, String raw) {
        var server = client.getSingleplayerServer();
        command = new CompletableFuture<>();
        var finished = command;
        server.execute(() -> {
            try {
                int result = server.getCommands().getDispatcher().execute(raw, server.createCommandSourceStack());
                if (result == 0) throw new AssertionError("World audit command returned zero " + raw);
                finished.complete(null);
            } catch (Exception | AssertionError failure) {
                finished.completeExceptionally(failure);
            }
        });
    }

    private static void assertOriginal(String description) throws Exception {
        var entries = quests();
        check(entries.size() == 1 && entries.getFirst().title().equals(ORIGINAL) && entries.getFirst().completed(),
                description);
    }

    static boolean upgrade(Minecraft client) throws Exception {
        if (!ready() || client.screen != null) return false;
        var saved = quests();
        check(saved.size() == 1 && saved.getFirst().title().equals("Keyboard audit")
                        && saved.getFirst().description().equals("One\nTwo\nThree\nFour")
                        && !saved.getFirst().completed(),
                "The revised client reads a world saved by the original released JAR");
        return true;
    }

    private static boolean ready() throws ReflectiveOperationException {
        return (boolean) journal("ready");
    }

    @SuppressWarnings("unchecked")
    static List<QuestView> quests() throws ReflectiveOperationException {
        return List.copyOf((Collection<QuestView>) journal("entries"));
    }

    static Object journal(String method) throws ReflectiveOperationException {
        var field = Class.forName("dev.solmara.questkeeper.client.QuestClient").getDeclaredField("JOURNAL");
        field.setAccessible(true);
        Object journal = field.get(null);
        var accessor = journal.getClass().getDeclaredMethod(method);
        accessor.setAccessible(true);
        return accessor.invoke(journal);
    }

    private void next() {
        step++;
        ticks = 0;
    }

    private static void check(boolean condition, String text) {
        if (!condition) throw new AssertionError(text);
        System.out.println("PASS " + text);
    }
}
