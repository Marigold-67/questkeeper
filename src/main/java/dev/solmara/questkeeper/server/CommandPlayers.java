package dev.solmara.questkeeper.server;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static net.minecraft.commands.Commands.argument;

final class CommandPlayers {
    private CommandPlayers() {}

    static RequiredArgumentBuilder<CommandSourceStack, String> player(String name) {
        return argument(name, StringArgumentType.string()).suggests(CommandPlayers::suggest);
    }

    static UUID resolve(CommandContext<CommandSourceStack> context, String argument) {
        String input = StringArgumentType.getString(context, argument);
        UUID uuid = uuid(input);
        if (uuid != null) {
            return uuid;
        }
        var players = context.getSource().getServer().getPlayerList();
        ServerPlayer account = players.getPlayerByName(input);
        if (account != null) {
            return account.getUUID();
        }
        List<Online> matches = online(context.getSource()).stream()
                .filter(player -> input.equalsIgnoreCase(player.nickname)).toList();
        if (matches.size() == 1) {
            return matches.getFirst().id;
        }
        if (matches.size() > 1) {
            throw new IllegalArgumentException("Several online players use that nickname. Choose an account name with Tab.");
        }
        throw new IllegalArgumentException("No online player matches that account name or nickname. Use a UUID for an offline player.");
    }

    private static CompletableFuture<Suggestions> suggest(CommandContext<CommandSourceStack> context,
                                                           SuggestionsBuilder builder) {
        List<Online> players = online(context.getSource());
        String prefix = builder.getRemainingLowerCase();
        char delimiter = prefix.isEmpty() ? 0 : prefix.charAt(0);
        boolean quoted = delimiter == '"' || delimiter == '\'';
        if (quoted) {
            prefix = prefix.substring(1);
        }
        for (Online player : players) {
            if (startsWith(player.account, prefix) || startsWith(player.nickname, prefix)) {
                var hint = player.nickname == null ? null : Component.literal("Nickname: " + player.nickname);
                builder.suggest(token(player.account, quoted ? delimiter : 0), hint);
            }
            if (startsWith(player.nickname, prefix) && uuid(player.nickname) == null
                    && players.stream().noneMatch(other -> player.nickname.equalsIgnoreCase(other.account)
                            || other != player && player.nickname.equalsIgnoreCase(other.nickname))) {
                builder.suggest(token(player.nickname, quoted ? delimiter : 0),
                        Component.literal("Account: " + player.account));
            }
        }
        return builder.buildFuture();
    }

    private static boolean startsWith(String name, String prefix) {
        return name != null && name.toLowerCase(Locale.ROOT).startsWith(prefix);
    }

    static String token(String text, int delimiter) {
        if (delimiter == 0) {
            return StringArgumentType.escapeIfRequired(text);
        }
        String quote = Character.toString(delimiter);
        return quote + text.replace("\\", "\\\\").replace(quote, "\\" + quote) + quote;
    }

    private static UUID uuid(String input) {
        if (input.length() != 36) {
            return null;
        }
        try {
            UUID id = UUID.fromString(input);
            return id.toString().equalsIgnoreCase(input) ? id : null;
        } catch (IllegalArgumentException notUuid) {
            return null;
        }
    }

    private static List<Online> online(CommandSourceStack source) {
        return online(source.getServer());
    }

    static List<Online> online(net.minecraft.server.MinecraftServer server) {
        return server.getPlayerList().getPlayers().stream().map(player -> {
            String account = player.getGameProfile().getName();
            String nickname = RpNames.nickname(player.getUUID());
            if (nickname == null) {
                Component tab = player.getTabListDisplayName();
                nickname = tab == null ? player.getDisplayName().getString() : tab.getString();
            }
            nickname = nickname.strip();
            if (nickname.isEmpty() || nickname.equalsIgnoreCase(account)
                    || nickname.codePoints().anyMatch(Character::isISOControl)) {
                nickname = null;
            }
            return new Online(player.getUUID(), account, nickname);
        }).toList();
    }

    record Online(UUID id, String account, String nickname) {}

    /** Optional RpEssentials lookup. Minecraft display names remain available without that mod. */
    private record RpNames(Method lookup, Method parseColors) {
        private static final RpNames HOOK = find();

        private static RpNames find() {
            if (!ModList.get().isLoaded("rpessentials")) {
                return null;
            }
            try {
                var manager = Class.forName("net.rp.rpessentials.identity.NicknameManager");
                var colors = Class.forName("net.rp.rpessentials.ColorHelper");
                return new RpNames(manager.getMethod("getNickname", UUID.class),
                        colors.getMethod("parseColors", String.class));
            } catch (ReflectiveOperationException | LinkageError unavailable) {
                return null;
            }
        }

        private static String nickname(UUID player) {
            if (HOOK == null) {
                return null;
            }
            try {
                var name = (String) HOOK.lookup.invoke(null, player);
                return name == null ? null : ((Component) HOOK.parseColors.invoke(null, name)).getString();
            } catch (ReflectiveOperationException | LinkageError unavailable) {
                return null;
            }
        }
    }
}
