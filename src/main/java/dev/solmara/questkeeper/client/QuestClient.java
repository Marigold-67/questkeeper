package dev.solmara.questkeeper.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.solmara.questkeeper.Questkeeper;
import dev.solmara.questkeeper.model.QuestKind;
import dev.solmara.questkeeper.model.QuestMove;
import dev.solmara.questkeeper.model.QuestText;
import dev.solmara.questkeeper.network.AdminPayloads;
import dev.solmara.questkeeper.network.QuestNetwork;
import dev.solmara.questkeeper.network.QuestPayloads;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.util.UUID;
import java.util.function.Consumer;

@Mod(value = Questkeeper.ID, dist = Dist.CLIENT)
public final class QuestClient {
    static final ClientJournal JOURNAL = new ClientJournal();
    private static final KeyMapping OPEN = new KeyMapping("key.questkeeper.journal", InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_K, "key.categories.questkeeper");
    private static HudSettings settings;
    private static QuestHud hud;
    private static int adminTicket;
    private static Consumer<AdminPayloads.Response> adminReply;

    public QuestClient(IEventBus modBus) {
        modBus.addListener(QuestClient::initialize);
        modBus.addListener(QuestClient::keys);
        modBus.addListener(QuestClient::layers);
        NeoForge.EVENT_BUS.addListener(QuestClient::tick);
        NeoForge.EVENT_BUS.addListener(QuestClient::logout);
    }

    static HudSettings settings() {
        return settings;
    }

    static QuestHud hud() {
        return hud;
    }

    private static boolean connected() {
        var connection = Minecraft.getInstance().getConnection();
        return connection != null && connection.hasChannel(QuestPayloads.Request.TYPE.id());
    }

    static boolean mayOpenAdmin() {
        var player = Minecraft.getInstance().player;
        return player != null && player.hasPermissions(2) && connected();
    }

    static boolean adminRequest(AdminPayloads.Action action, QuestKind category, UUID player, UUID quest, int page,
                                String query, QuestText text, Consumer<AdminPayloads.Response> callback) {
        return adminRequest(action, category, player, quest, page, query, text, null, callback);
    }

    static boolean adminRequest(AdminPayloads.Action action, QuestKind category, UUID player, UUID quest, int page,
                                String query, QuestText text, QuestMove move,
                                Consumer<AdminPayloads.Response> callback) {
        return sendAdmin(ticket -> new AdminPayloads.Request(ticket, action, category, player, quest, page,
                query, text == null ? "" : text.title(), text == null ? "" : text.description(), move), callback);
    }

    static boolean adminPlayers(int page, String query, AdminPayloads.PlayerOptions options,
                                Consumer<AdminPayloads.Response> callback) {
        return sendAdmin(ticket -> new AdminPayloads.Request(ticket, AdminPayloads.Action.PLAYERS, QuestKind.PERSONAL,
                null, null, page, query, "", "", null, options), callback);
    }

    private static boolean sendAdmin(java.util.function.IntFunction<AdminPayloads.Request> request,
                                     Consumer<AdminPayloads.Response> callback) {
        if (!connected()) {
            return false;
        }
        if (++adminTicket == 0) {
            adminTicket++;
        }
        adminReply = callback;
        PacketDistributor.sendToServer(request.apply(adminTicket));
        return true;
    }

    static boolean submit(QuestPayloads.Request request) {
        if (JOURNAL.busy() || !JOURNAL.ready() || !connected()) {
            return false;
        }
        JOURNAL.begin(request.action());
        PacketDistributor.sendToServer(request);
        return true;
    }

    static void requestSync() {
        if (connected()) {
            JOURNAL.startSync();
            PacketDistributor.sendToServer(QuestPayloads.Request.sync());
        } else {
            JOURNAL.syncFailed("Questkeeper is unavailable on this server.");
        }
        refresh();
    }

    private static void openJournal(boolean requestMissing) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || !connected()) {
            if (client.player != null) {
                client.player.displayClientMessage(Component.literal("Questkeeper is unavailable on this server."), false);
            }
            return;
        }
        if (!(client.screen instanceof JournalScreen)) {
            client.setScreen(new JournalScreen());
        }
        if (requestMissing && !JOURNAL.ready()) {
            requestSync();
        }
    }

    private static void receive(CustomPacketPayload payload) {
        Minecraft client = Minecraft.getInstance();
        switch (payload) {
            case QuestPayloads.Snapshot snapshot -> {
                if (JOURNAL.accept(snapshot)) {
                    refresh();
                    if (snapshot.openJournal()) {
                        openJournal(false);
                    }
                }
            }
            case QuestPayloads.Change change -> {
                JOURNAL.accept(change);
                refresh();
            }
            case QuestPayloads.Reordered reordered -> {
                JOURNAL.accept(reordered);
                refresh();
            }
            case QuestPayloads.Reply reply -> {
                if (reply.action() == QuestPayloads.Action.SYNC) {
                    if (!reply.error().isEmpty()) {
                        JOURNAL.syncFailed(reply.error());
                    }
                    refresh();
                } else {
                    JOURNAL.finish(reply.action(), reply.error());
                    if (client.screen instanceof QuestForm form) {
                        form.reply(reply);
                    } else if (client.screen instanceof JournalScreen journal) {
                        journal.refresh();
                    }
                }
            }
            case AdminPayloads.Response response -> {
                if (response.ticket() == 0) {
                    var parent = client.screen instanceof JournalScreen journal ? journal : new JournalScreen();
                    client.setScreen(new AdminScreen(parent));
                } else if (response.ticket() == adminTicket && adminReply != null) {
                    var callback = adminReply;
                    adminReply = null;
                    callback.accept(response);
                }
            }
            default -> {}
        }
    }

    private static void refresh() {
        hud.dataChanged();
        if (Minecraft.getInstance().screen instanceof JournalScreen journal) {
            journal.refresh();
        }
    }

    private static void initialize(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            settings = HudSettings.load(Minecraft.getInstance().gameDirectory.toPath());
            hud = new QuestHud(JOURNAL, settings, Minecraft.getInstance().font);
            QuestNetwork.setClientReceiver(QuestClient::receive);
        });
    }

    private static void keys(RegisterKeyMappingsEvent event) {
        event.register(OPEN);
    }

    private static void layers(RegisterGuiLayersEvent event) {
        event.registerAboveAll(ResourceLocation.fromNamespaceAndPath(Questkeeper.ID, "tracker"), (graphics, delta) -> {
            Minecraft client = Minecraft.getInstance();
            if (hud != null && client.player != null && client.screen == null && !client.options.hideGui) {
                hud.renderGameplay(graphics);
            }
        });
    }

    private static void tick(ClientTickEvent.Post event) {
        while (OPEN.consumeClick()) {
            if (Minecraft.getInstance().screen == null) {
                openJournal(true);
            }
        }
    }

    private static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        JOURNAL.clear();
        adminReply = null;
        if (hud != null) {
            hud.dataChanged();
        }
    }
}
