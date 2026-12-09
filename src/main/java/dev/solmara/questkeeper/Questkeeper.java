package dev.solmara.questkeeper;

import dev.solmara.questkeeper.network.QuestNetwork;
import dev.solmara.questkeeper.server.QuestServer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;

@Mod(Questkeeper.ID)
public final class Questkeeper {
    public static final String ID = "questkeeper";

    public Questkeeper(IEventBus modBus) {
        modBus.addListener(QuestNetwork::register);
        QuestServer.register();
    }
}
