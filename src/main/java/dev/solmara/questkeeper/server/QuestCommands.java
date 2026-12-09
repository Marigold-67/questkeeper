package dev.solmara.questkeeper.server;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import dev.solmara.questkeeper.model.QuestKind;
import dev.solmara.questkeeper.model.QuestText;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

final class QuestCommands {
    static final int ADMIN_LEVEL = 2;
    private static final int PAGE_SIZE = 8;

    private QuestCommands() {}

    static void register(RegisterCommandsEvent event) {
        var root = literal("questkeeper")
                .executes(context -> {
                    QuestServer.sendJournal(context.getSource().getPlayerOrException(), true);
                    return 1;
                });
        var admin = literal("admin").requires(source -> source.hasPermission(ADMIN_LEVEL))
                .executes(context -> {
                    QuestServer.openAdmin(context.getSource().getPlayerOrException());
                    return 1;
                });
        admin.then(literal("assign").then(withText(CommandPlayers.player("player"),
                (context, description) -> create(context, QuestKind.ASSIGNED, description, false))));
        admin.then(literal("global").then(withText(literal("add"),
                (context, description) -> create(context, QuestKind.GLOBAL, description, false)))
                .then(withText(literal("milestone"),
                        (context, description) -> create(context, QuestKind.GLOBAL, description, true))));
        admin.then(literal("list")
                .executes(context -> run(context, quests -> list(context, quests, 1)))
                .then(argument("page", IntegerArgumentType.integer(1))
                        .executes(context -> run(context, quests -> list(context, quests, page(context))))));
        admin.then(literal("edit").then(withText(questArgument(),
                (context, description) -> run(context, quests -> {
                    QuestDefinition changed = quests.editManaged(resolve(context, quests), title(context), description);
                    QuestServer.publish(context.getSource().getServer(), changed, false);
                    success(context, Component.literal("Updated ").append(questLine(changed)));
                }))));
        admin.then(literal("remove").then(questArgument()
                .executes(context -> run(context, quests -> {
                    QuestDefinition removed = quests.removeManaged(resolve(context, quests));
                    QuestServer.publish(context.getSource().getServer(), removed, true);
                    success(context, Component.literal("Removed ").append(questLine(removed)));
                }))));
        var status = questArgument()
                .executes(context -> run(context, quests -> status(context, quests, 1, null)))
                .then(argument("page", IntegerArgumentType.integer(1))
                        .executes(context -> run(context, quests -> status(context, quests, page(context), null))))
                .then(literal("player").then(CommandPlayers.player("target")
                        .executes(context -> run(context,
                                quests -> status(context, quests, 1, CommandPlayers.resolve(context, "target"))))));
        admin.then(literal("status").then(status));
        admin.then(sharedStatusCommand("complete", true));
        admin.then(sharedStatusCommand("reopen", false));
        event.getDispatcher().register(root.then(admin));
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> sharedStatusCommand(
            String name, boolean completed) {
        return literal(name).then(questArgument().executes(context -> run(context, quests -> {
            QuestDefinition changed = quests.completeGlobal(resolve(context, quests), completed);
            QuestServer.publish(context.getSource().getServer(), changed, false);
            success(context, Component.literal(completed ? "Completed " : "Reopened ").append(questLine(changed)));
        })));
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> questArgument() {
        return argument("quest", StringArgumentType.string()).suggests(QuestCommands::suggestIds);
    }

    private static <T extends ArgumentBuilder<CommandSourceStack, T>> T withText(T parent, TextCommand command) {
        return parent.then(argument("title", StringArgumentType.string())
                .suggests((context, builder) -> quoteHint(builder, "Put a multi-word title in double quotes"))
                .executes(context -> command.run(context, null))
                .then(argument("description", StringArgumentType.string())
                        .suggests((context, builder) -> quoteHint(builder, "Put a multi-word description in double quotes"))
                        .executes(context -> command.run(context, StringArgumentType.getString(context, "description")))));
    }

    private static CompletableFuture<Suggestions> quoteHint(SuggestionsBuilder builder, String hint) {
        if (builder.getRemaining().isEmpty()) {
            builder.suggest("\"", Component.literal(hint));
        }
        return builder.buildFuture();
    }

    private static CompletableFuture<Suggestions> suggestIds(CommandContext<CommandSourceStack> context,
                                                             SuggestionsBuilder builder) {
        try {
            String input = builder.getRemainingLowerCase();
            char quote = input.isEmpty() ? 0 : input.charAt(0);
            boolean quoted = quote == '"' || quote == '\'';
            String prefix = quoted ? input.substring(1) : input;
            List<QuestDefinition> managed = QuestServer.service(context.getSource().getServer()).managed();
            managed.stream()
                    .filter(quest -> quest.id().toString().startsWith(prefix)
                            || quest.text().title().toLowerCase(Locale.ROOT).startsWith(prefix))
                    .limit(24)
                    .forEach(quest -> {
                        Component label = questLine(quest);
                        String title = quest.text().title();
                        if (referenceMatches(managed, title).equals(List.of(quest))) {
                            builder.suggest(CommandPlayers.token(title, quoted ? quote : '"'), label);
                        }
                        if (!quoted) {
                            builder.suggest(quest.id().toString(), label);
                        }
                    });
        } catch (IllegalStateException unavailable) {
            // Quest data can be unavailable while a world is starting or after a failed load.
        }
        return builder.buildFuture();
    }

    private static int create(CommandContext<CommandSourceStack> context, QuestKind kind, String description,
                              boolean milestone) {
        return run(context, quests -> {
            UUID recipient = kind == QuestKind.ASSIGNED ? CommandPlayers.resolve(context, "player") : null;
            QuestDefinition quest = quests.createManaged(kind, creator(context), recipient,
                    new QuestText(title(context), description == null ? "" : description), milestone);
            QuestServer.publish(context.getSource().getServer(), quest, false);
            success(context, Component.literal("Created ").append(questLine(quest)));
        });
    }

    private static void list(CommandContext<CommandSourceStack> context, QuestService quests, int page) {
        List<QuestDefinition> entries = quests.managed();
        var window = window(entries, page);
        success(context, Component.literal("Assigned and global quests (" + entries.size() + ")"
                + pageLabel(entries.size(), page)));
        for (QuestDefinition quest : window) {
            success(context, questLine(quest));
        }
    }

    private static void status(CommandContext<CommandSourceStack> context, QuestService quests, int page, UUID player) {
        QuestDefinition quest = quests.requireManaged(resolve(context, quests));
        if (quest.kind() == QuestKind.GLOBAL) {
            if (quest.milestone() && player != null) {
                describe(context, quest);
                success(context, completion(context, player, quests.progress(quest).get(player)));
                return;
            }
            if (page != 1 || player != null) {
                throw new IllegalArgumentException("Omit the player and page to view the shared quest status.");
            }
            describe(context, quest);
            success(context, Component.literal(quest.sharedCompletedAt() == 0 ? "Shared status: In progress."
                    : "Shared status: Complete at " + Instant.ofEpochMilli(quest.sharedCompletedAt())));
            if (quest.milestone()) {
                success(context, Component.literal(quests.progress(quest).size() + " players checked off this milestone."));
            }
            return;
        }
        if (player != null && !player.equals(quest.recipient())) {
            throw new IllegalArgumentException("That player is not the recipient of this quest.");
        }
        if (page != 1) {
            throw new IllegalArgumentException("Only page 1 is available for a single player's progress.");
        }
        describe(context, quest);
        success(context, completion(context, quest.recipient(), quests.progress(quest).get(quest.recipient())));
    }

    private static void describe(CommandContext<CommandSourceStack> context, QuestDefinition quest) {
        success(context, questLine(quest));
        if (!quest.text().description().isBlank()) {
            success(context, Component.literal(quest.text().description()));
        }
    }

    private static Component completion(CommandContext<CommandSourceStack> context, UUID player, Long time) {
        ServerPlayer online = context.getSource().getServer().getPlayerList().getPlayer(player);
        String identity = online == null ? "" : online.getGameProfile().getName() + " ";
        return Component.literal(identity).append(copyId(player))
                .append(time == null ? " · Incomplete" : " · Complete at " + Instant.ofEpochMilli(time));
    }

    private static <T> List<T> window(List<T> entries, int page) {
        int pages = Math.max(1, (entries.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        if (page > pages) {
            throw new IllegalArgumentException("Page must be between 1 and " + pages + ".");
        }
        int from = (page - 1) * PAGE_SIZE;
        return entries.subList(from, Math.min(from + PAGE_SIZE, entries.size()));
    }

    private static String pageLabel(int count, int page) {
        return count > PAGE_SIZE ? " · Page " + page + "/" + ((count + PAGE_SIZE - 1) / PAGE_SIZE) : "";
    }

    private static MutableComponent questLine(QuestDefinition quest) {
        var line = Component.literal("[" + (quest.milestone() ? "Milestone" : quest.kind().label())
                        + "] " + quest.text().title() + " · ")
                .append(Component.literal(quest.id().toString().substring(0, 8))
                        .withStyle(style -> style.withColor(ChatFormatting.AQUA)
                                .withHoverEvent(new net.minecraft.network.chat.HoverEvent(
                                        net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT,
                                        Component.literal("Copy full ID: " + quest.id())))
                                .withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD,
                                        quest.id().toString()))));
        if (quest.recipient() != null) {
            line.append(" · Recipient ").append(copyId(quest.recipient()));
        }
        return line;
    }

    private static Component copyId(UUID id) {
        return Component.literal(id.toString()).withStyle(style -> style.withColor(ChatFormatting.AQUA)
                .withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, id.toString())));
    }

    private static String creator(CommandContext<CommandSourceStack> context) {
        return context.getSource().getEntity() instanceof ServerPlayer player
                ? player.getUUID().toString() : context.getSource().getTextName();
    }

    private static String title(CommandContext<CommandSourceStack> context) {
        return StringArgumentType.getString(context, "title");
    }

    private static UUID resolve(CommandContext<CommandSourceStack> context, QuestService quests) {
        List<QuestDefinition> matches = referenceMatches(quests.managed(), StringArgumentType.getString(context, "quest"));
        if (matches.size() == 1) {
            return matches.getFirst().id();
        }
        throw new IllegalArgumentException(matches.isEmpty() ? "No assigned or global quest matches that title or ID."
                : "Several quests match. Use the full UUID from /questkeeper admin list.");
    }

    private static List<QuestDefinition> referenceMatches(List<QuestDefinition> managed, String input) {
        String key = input.toLowerCase(Locale.ROOT);
        var exactId = managed.stream().filter(quest -> quest.id().toString().equals(key)).findFirst();
        if (exactId.isPresent()) {
            return List.of(exactId.get());
        }
        boolean prefix = key.matches("[0-9a-f]{8,32}") || key.matches("[0-9a-f-]{9,35}");
        return managed.stream().filter(quest -> quest.text().title().equalsIgnoreCase(input)
                || prefix && quest.id().toString().startsWith(key)).toList();
    }

    private static int page(CommandContext<CommandSourceStack> context) {
        return IntegerArgumentType.getInteger(context, "page");
    }

    private static void success(CommandContext<CommandSourceStack> context, Component text) {
        context.getSource().sendSuccess(() -> text, false);
    }

    private static int run(CommandContext<CommandSourceStack> context, AdminOperation operation) {
        if (!context.getSource().hasPermission(ADMIN_LEVEL)) {
            context.getSource().sendFailure(Component.literal("Questkeeper administration requires permission level 2."));
            return 0;
        }
        try {
            operation.run(QuestServer.service(context.getSource().getServer()));
            return 1;
        } catch (IllegalArgumentException | IllegalStateException invalid) {
            context.getSource().sendFailure(Component.literal(invalid.getMessage()));
        } catch (IOException failure) {
            context.getSource().sendFailure(Component.literal(QuestServer.saveFailure(failure)));
        }
        return 0;
    }

    @FunctionalInterface
    private interface AdminOperation {
        void run(QuestService quests) throws IOException;
    }

    @FunctionalInterface
    private interface TextCommand {
        int run(CommandContext<CommandSourceStack> context, String description) throws CommandSyntaxException;
    }
}
