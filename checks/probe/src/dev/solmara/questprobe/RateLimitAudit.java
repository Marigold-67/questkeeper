package dev.solmara.questprobe;

import dev.solmara.questkeeper.model.QuestText;
import dev.solmara.questkeeper.network.QuestPayloads;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;

import static dev.solmara.questprobe.GuiAudit.*;

final class RateLimitAudit {
    private int step;
    private int ticks;
    private long burstTime;

    boolean tick(Minecraft client) throws Exception {
        if (++ticks > 450) throw new AssertionError("Rate-limit test timed out at step " + step);
        var screen = client.screen;
        switch (step) {
            case 0 -> {
                if (!(boolean) WorldAudit.journal("ready") || screen != null) return false;
                PacketDistributor.sendToServer(QuestPayloads.Request.create(new QuestText("Sync test quest", "")));
                client.getConnection().sendCommand("questkeeper");
                next();
            }
            case 1 -> {
                if (!named(screen, "JournalScreen") || rows(screen) != 1) return false;
                for (int i = 0; i < 13; i++) {
                    PacketDistributor.sendToServer(QuestPayloads.Request.sync());
                }
                burstTime = System.nanoTime();
                next();
            }
            case 2 -> {
                if (!WorldAudit.journal("syncError").toString().contains("Too many")) return false;
                check(!button(screen, "Add Quest").visible && button(screen, "Retry").active,
                        "A real server cooldown presents Retry in the journal");
                next();
            }
            case 3 -> {
                if (System.nanoTime() - burstTime < 1_200_000_000L) return false;
                click(screen, button(screen, "Retry"));
                next();
            }
            case 4 -> {
                if (!(boolean) WorldAudit.journal("ready")) return false;
                check(WorldAudit.journal("syncError").toString().isEmpty() && rows(screen) == 1
                                && button(screen, "Add Quest").active && !button(screen, "Retry").visible,
                        "Retry after the actual cooldown restores the synchronized journal and controls");
                return true;
            }
            default -> throw new AssertionError(step);
        }
        return false;
    }

    private void next() {
        step++;
        ticks = 0;
    }
}
