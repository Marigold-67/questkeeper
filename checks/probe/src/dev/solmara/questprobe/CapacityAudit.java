package dev.solmara.questprobe;

import dev.solmara.questkeeper.model.QuestKind;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractSelectionList;
import net.minecraft.client.gui.components.EditBox;
import dev.solmara.questkeeper.client.DescriptionEditor;

import static dev.solmara.questprobe.GuiAudit.*;

final class CapacityAudit {
    private int step;
    private int ticks;

    boolean tick(Minecraft client) throws Exception {
        if (++ticks > 450) throw new AssertionError("Full journal test timed out at step " + step);
        var screen = client.screen;
        switch (step) {
            case 0 -> {
                if (!(boolean) WorldAudit.journal("ready") || screen != null) return false;
                var views = WorldAudit.quests();
                check(views.size() == 300 && views.stream().allMatch(quest ->
                                quest.title().length() == 100 && quest.description().length() == 1000),
                        "A full 300-quest journal with maximum-length titles and descriptions arrives on login");
                for (QuestKind kind : QuestKind.values()) {
                    check(views.stream().filter(quest -> quest.kind() == kind).count() == 100,
                            "Snapshot includes 100 " + kind.label() + " quests");
                }
                client.getConnection().sendCommand("questkeeper");
                next();
            }
            case 1 -> {
                if (!named(screen, "JournalScreen") || !button(screen, "Add Quest").active) return false;
                for (String label : new String[]{"Assigned", "Global", "Personal"}) {
                    click(screen, button(screen, label));
                    check(rows(screen) == 100, label + " tab displays its 100 entries");
                }
                var list = widget(screen, AbstractSelectionList.class);
                check(screen.mouseScrolled(list.getRowLeft() + 10, list.getY() + 9, 0, -60)
                                && list.getScrollAmount() > 0,
                        "Mouse wheel scrolls through a full journal");
                click(screen, button(screen, "Add Quest"));
                next();
            }
            case 2 -> {
                if (!named(screen, "QuestForm")) return false;
                widget(screen, EditBox.class).setValue("One too many");
                widget(screen, DescriptionEditor.class).setValue("Keep this draft when the quota applies.");
                click(screen, button(screen, "Save"));
                next();
            }
            case 3 -> {
                if (!named(screen, "QuestForm") || !button(screen, "Save").active) return false;
                var error = screen.getClass().getDeclaredField("error");
                error.setAccessible(true);
                check(error.get(screen).toString().contains("limited to 100")
                                && widget(screen, EditBox.class).getValue().equals("One too many"),
                        "Attempt 101 produces a usable quota error and preserves the draft");
                click(screen, button(screen, "Cancel"));
                check(rows(client.screen) == 100 && WorldAudit.quests().size() == 300,
                        "A quota rejection leaves all existing journal records intact");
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
