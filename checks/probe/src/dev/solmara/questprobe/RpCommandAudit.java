package dev.solmara.questprobe;

import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import net.minecraft.client.Minecraft;
import net.neoforged.fml.ModList;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static dev.solmara.questprobe.GuiAudit.check;

final class RpCommandAudit {
    private int step;
    private CompletableFuture<Void> seeded;
    private CompletableFuture<Suggestions> suggested;
    private static final String PREFIX = "questkeeper admin assign Harb";

    boolean tick(Minecraft client) throws Exception {
        var connection = client.getConnection();
        var server = client.getSingleplayerServer();
        switch (step) {
            case 0 -> {
                check(ModList.get().isLoaded("rpessentials"), "RpEssentials is installed in this fixture");
                UUID uuid = client.player.getUUID();
                seeded = new CompletableFuture<>();
                server.execute(() -> {
                    try {
                        var player = server.getPlayerList().getPlayer(uuid);
                        var manager = Class.forName("net.rp.rpessentials.identity.NicknameManager");
                        manager.getMethod("setNickname", UUID.class, String.class).invoke(null, uuid, "&aHarbor Keeper");
                        server.getPlayerList().op(player.getGameProfile());
                        server.getCommands().sendCommands(player);
                        seeded.complete(null);
                    } catch (Exception failure) {
                        seeded.completeExceptionally(failure);
                    }
                });
                step++;
            }
            case 1 -> {
                if (!seeded.isDone()) return false;
                seeded.join();
                var commands = connection.getCommands();
                var questkeeper = commands.getRoot().getChild("questkeeper");
                if (questkeeper == null || questkeeper.getChild("admin") == null) return false;
                suggested = commands.getCompletionSuggestions(commands.parse(PREFIX, connection.getSuggestionsProvider()));
                step++;
            }
            case 2 -> {
                if (!suggested.isDone()) return false;
                var options = suggested.join().getList();
                Suggestion choice = options.stream()
                        .filter(value -> value.getText().equals("\"Harbor Keeper\"")).findFirst()
                        .orElseThrow(() -> new AssertionError("Expected nickname in " + options));
                check(choice.getTooltip() != null && choice.getTooltip().getString().contains("QuestProbe"),
                        "A real client receives the uncolored RpEssentials nickname with account tooltip");
                connection.sendCommand(choice.apply(PREFIX) + " \"Your mom\" \"Find the missing letter.\"");
                step++;
            }
            case 3 -> {
                var quests = WorldAudit.quests();
                if (quests.isEmpty()) return false;
                var quest = quests.getFirst();
                check(quest.kind() == dev.solmara.questkeeper.model.QuestKind.ASSIGNED
                                && quest.title().equals("Your mom")
                                && quest.description().equals("Find the missing letter."),
                        "The client can accept the nickname completion and assign a multi-word quest");
                return true;
            }
            default -> throw new AssertionError(step);
        }
        return false;
    }
}
