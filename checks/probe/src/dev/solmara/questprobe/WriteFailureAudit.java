package dev.solmara.questprobe;

import dev.solmara.questkeeper.model.QuestText;
import dev.solmara.questkeeper.network.QuestPayloads;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractSelectionList;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.EditBox;
import dev.solmara.questkeeper.client.DescriptionEditor;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.network.PacketDistributor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

import static dev.solmara.questprobe.GuiAudit.*;

final class WriteFailureAudit {
    private int step;
    private int ticks;
    private Path file;
    private Path backup;
    private CompletableFuture<Void> io;

    boolean tick(Minecraft client) throws Exception {
        if (++ticks > 450) throw new AssertionError("Write error audit timed out at step " + step);
        if (io != null && io.isCompletedExceptionally()) io.join();
        var screen = client.screen;
        switch (step) {
            case 0 -> {
                if (!(boolean) WorldAudit.journal("ready") || screen != null) return false;
                PacketDistributor.sendToServer(QuestPayloads.Request.create(new QuestText("Existing quest", "Keep this.")));
                next();
            }
            case 1 -> {
                if (WorldAudit.quests().size() != 1) return false;
                file = client.getSingleplayerServer().getWorldPath(LevelResource.ROOT).resolve("data/questkeeper.json");
                backup = file.resolveSibling("questkeeper-before-test.json");
                doIo(client, () -> {
                    Files.move(file, backup);
                    Files.createDirectory(file);
                    Files.writeString(file.resolve("fixture-marker"), "prevent replacement in isolated test");
                });
                client.getConnection().sendCommand("questkeeper");
                next();
            }
            case 2 -> {
                if (!io.isDone() || !named(screen, "JournalScreen") || !button(screen, "Add Quest").active) return false;
                var list = widget(screen, AbstractSelectionList.class);
                clickAt(screen, list.getRowLeft() + 10, list.getY() + 9);
                click(screen, widget(screen, Checkbox.class));
                click(screen, button(screen, "Edit HUD"));
                next();
            }
            case 3 -> {
                if (!named(screen, "HudEditor") || (boolean) WorldAudit.journal("busy")) return false;
                check(WorldAudit.journal("mutationError").toString().contains("could not be saved"),
                        "A failed completion retains the server error while the HUD editor is open");
                check(!WorldAudit.quests().getFirst().completed(), "Failed completion did not change client progress");
                click(screen, button(screen, "Done"));
                check(!widget(client.screen, Checkbox.class).selected(), "Returning from the HUD shows authoritative progress");
                click(client.screen, button(client.screen, "Add Quest"));
                next();
            }
            case 4 -> {
                if (!named(screen, "QuestForm")) return false;
                widget(screen, EditBox.class).setValue("Draft must survive");
                widget(screen, DescriptionEditor.class).setValue("Saved after recovery");
                click(screen, button(screen, "Save"));
                next();
            }
            case 5 -> {
                if (!named(screen, "QuestForm") || !button(screen, "Save").active) return false;
                var error = screen.getClass().getDeclaredField("error");
                error.setAccessible(true);
                check(error.get(screen).toString().contains("could not be saved"), "Form displays a failed-write error");
                check(widget(screen, EditBox.class).getValue().equals("Draft must survive")
                                && widget(screen, DescriptionEditor.class).getValue().equals("Saved after recovery"),
                        "A failed write leaves both draft fields intact and re-enables editing");
                doIo(client, () -> {
                    Files.delete(file.resolve("fixture-marker"));
                    Files.delete(file);
                    Files.move(backup, file);
                });
                next();
            }
            case 6 -> {
                if (!io.isDone()) return false;
                click(screen, button(screen, "Save"));
                next();
            }
            case 7 -> {
                if (!named(screen, "JournalScreen") || rows(screen) != 2) return false;
                check(Files.readString(file).contains("Draft must survive") && WorldAudit.quests().size() == 2,
                        "Retry after disk recovery persists the draft once");
                return true;
            }
            default -> throw new AssertionError(step);
        }
        return false;
    }

    private void doIo(Minecraft client, IoAction action) {
        io = new CompletableFuture<>();
        var finished = io;
        client.getSingleplayerServer().execute(() -> {
            try {
                action.run();
                finished.complete(null);
            } catch (Exception failure) {
                finished.completeExceptionally(failure);
            }
        });
    }

    private void next() {
        step++;
        ticks = 0;
    }

    @FunctionalInterface
    private interface IoAction {
        void run() throws Exception;
    }
}
