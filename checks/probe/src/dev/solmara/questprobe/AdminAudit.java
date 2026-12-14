package dev.solmara.questprobe;

import dev.solmara.questkeeper.client.DescriptionEditor;
import dev.solmara.questkeeper.model.QuestKind;
import dev.solmara.questkeeper.model.QuestText;
import dev.solmara.questkeeper.model.QuestView;
import dev.solmara.questkeeper.network.QuestPayloads;
import dev.solmara.questkeeper.server.QuestServer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractScrollWidget;
import net.minecraft.client.gui.components.AbstractSelectionList;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.concurrent.CompletableFuture;
import java.util.List;

import static dev.solmara.questprobe.GuiAudit.*;

final class AdminAudit {
    private static final String TITLE = "Find the Cure";
    private static final String INTRO = "- [pink]***Talk to Solomon***[/pink]";
    private static final String DESCRIPTION = INTRO + "\n" + "- Visit the lighthouse\n".repeat(26) + "Review your notes.";
    private CompletableFuture<Void> fixture;
    private int step, ticks;

    boolean tick(Minecraft client) throws Exception {
        if (++ticks > 200) throw new AssertionError("Admin audit timed out at " + step + ", screen " + client.screen);
        if (ticks < 4) return false;
        Screen screen = client.screen;
        switch (step) {
            case 0 -> {
                if (screen != null) return false;
                var server = client.getSingleplayerServer();
                var profile = client.player.getGameProfile();
                fixture = CompletableFuture.runAsync(() -> server.getPlayerList().op(profile), server);
            }
            case 1 -> {
                if (!fixture.isDone()) return false;
                fixture.join();
                client.getConnection().sendCommand("questkeeper admin");
            }
            case 2 -> {
                if (!named(screen, "AdminScreen") || rows(screen) == 0) return false;
                selectFirst(screen);
                click(screen, button(screen, "Open Profile"));
            }
            case 3 -> {
                click(screen, button(screen, "Assigned"));
            }
            case 4 -> {
                click(screen, button(screen, "Assign"));
            }
            case 5 -> {
                if (!named(screen, "QuestForm")) return false;
                widget(screen, EditBox.class).setValue("Check the docks");
                widget(screen, DescriptionEditor.class).setValue("Speak to the watch.");
                click(screen, button(screen, "Save"));
            }
            case 6 -> {
                if (!named(screen, "AdminScreen") || rows(screen) != 1) return false;
                selectFirst(screen);
                click(screen, button(screen, "Edit"));
            }
            case 7 -> {
                if (!named(screen, "QuestForm")) return false;
                check(widget(screen, EditBox.class).getValue().equals("Check the docks"), "Profile edit opens the assigned quest");
                widget(screen, EditBox.class).setValue("Check the lighthouse");
                click(screen, button(screen, "Save"));
            }
            case 8 -> {
                if (!named(screen, "AdminScreen") || rows(screen) != 1
                        || WorldAudit.quests().stream().noneMatch(quest -> quest.title().equals("Check the lighthouse"))) {
                    return false;
                }
                selectFirst(screen);
                click(screen, button(screen, "Remove"));
            }
            case 9 -> {
                if (!named(screen, "ConfirmScreen")) return false;
                click(screen, button(screen, "Yes"));
            }
            case 10 -> {
                if (!named(screen, "AdminScreen") || rows(screen) != 0 || !WorldAudit.quests().isEmpty()) return false;
                check(true, "Removing an assignment from the profile updates the recipient journal");
                click(screen, button(screen, "Manage Globals"));
            }
            case 11 -> click(screen, button(screen, "Add Milestone"));
            case 12 -> {
                if (!named(screen, "QuestForm")) return false;
                widget(screen, EditBox.class).setValue(TITLE);
                var editor = widget(screen, DescriptionEditor.class);
                String line = "Talk to Solomon";
                editor.setValue(line);
                double x = editor.getX() + 4;
                double y = editor.getY() + 6;
                double end = x + client.font.width(line) + 1;
                check(screen.mouseClicked(x, y, 0), "Description accepts mouse selection");
                screen.mouseDragged(end, y, 0, end - x, 0);
                screen.mouseReleased(end, y, 0);
                click(screen, button(screen, "Bold"));
                check(editor.getValue().equals("**Talk to Solomon**"), "Bold formats the selected text");
                click(screen, button(screen, "Italic"));
                check(editor.getValue().equals("***Talk to Solomon***"), "Italic combines with bold");
                click(screen, button(screen, "Color"));
                click(screen, button(screen, "Pink"));
                click(screen, button(screen, "Bullets"));
                check(editor.getValue().equals(INTRO), "Pink text can appear inside a bulleted list");
                click(screen, button(screen, "Numbered"));
                check(editor.getValue().equals("1. " + INTRO.substring(2)), "Numbered list preserves inline formatting");
                editor.setValue(DESCRIPTION);
                dragText(screen, editor);
                click(screen, button(screen, "Preview"));
                var preview = screen.children().stream().filter(child -> child.getClass().getSimpleName().equals("QuestDescription"))
                        .map(AbstractScrollWidget.class::cast).findFirst().orElseThrow();
                var property = preview.getClass().getDeclaredField("content");
                property.setAccessible(true);
                Component content = (Component) property.get(preview);
                check(content.getString().startsWith("• Talk to Solomon\n")
                                && content.getSiblings().stream().anyMatch(span -> span.getStyle().isItalic()
                                && span.getStyle().isBold() && span.getStyle().getColor().getValue() == 0xff9ed7),
                        "Preview renders styled, colored description text and list bullets");
                dragText(screen, preview);
                click(screen, button(screen, "Save"));
            }
            case 13 -> {
                if (!named(screen, "AdminScreen") || rows(screen) != 1) return false;
                var view = WorldAudit.quests().getFirst();
                check(view.milestone() && view.description().equals(DESCRIPTION),
                        "Milestone and formatted description synchronize through the real connection");
                check(ClientProbe.shown("GLOBAL").contains(TITLE), "In-progress milestone appears in the HUD");
                selectFirst(screen);
                click(screen, button(screen, "Complete"));
            }
            case 14 -> {
                if (!named(screen, "ConfirmScreen")) return false;
                click(screen, button(screen, "Yes"));
            }
            case 15 -> {
                if (!named(screen, "AdminScreen") || !WorldAudit.quests().getFirst().sharedCompleted()) return false;
                check(!ClientProbe.shown("GLOBAL").contains(TITLE), "Shared completion removes the milestone from the active HUD");
                var server = client.getSingleplayerServer();
                fixture = CompletableFuture.runAsync(() -> {
                    try {
                        var commands = server.getCommands().getDispatcher();
                        for (int i = 0; i < 13; i++) commands.execute("questkeeper admin global add ScrollQuest" + i,
                                server.createCommandSourceStack().withPermission(4));
                    } catch (Exception failure) {
                        throw new IllegalStateException(failure);
                    }
                }, server);
            }
            case 16 -> {
                if (!fixture.isDone()) return false;
                fixture.join();
                click(screen, button(screen, "Refresh"));
            }
            case 17 -> {
                if (rows(screen) != 14) return false;
                dragToEnd(screen, 1);
            }
            case 18 -> {
                if (!WorldAudit.quests().getLast().title().equals("ScrollQuest0") || !button(screen, "Complete").active) {
                    return false;
                }
                check(true, "Admin reorder moves a global quest beyond the initially visible rows");
                dragList(screen);
                click(screen, button(screen, "Back"));
                click(client.screen, button(client.screen, "Global"));
                selectFirst(client.screen);
                var checkbox = widget(client.screen, Checkbox.class);
                check(checkbox.active && !checkbox.selected(), "Milestone has its own unchecked player checkbox");
                click(client.screen, checkbox);
                check(button(client.screen, "Admin").visible, "Operator can open the panel from the journal");
                dragText(client.screen, widget(client.screen, AbstractScrollWidget.class));
                var list = widget(client.screen, AbstractSelectionList.class);
                check(clickAt(client.screen, list.getRowLeft() + 8, list.getY() + 28),
                        "A normal global can be selected in the player journal");
                check(client.screen.children().stream().noneMatch(Checkbox.class::isInstance),
                        "The normal global has no player completion checkbox");
                dragList(client.screen);
                check(true, "Both admin and player quest lists scroll using a dragged thumb without a wheel");
            }
            case 19 -> {
                if (!WorldAudit.quests().getFirst().completed()) return false;
                check(WorldAudit.quests().getFirst().sharedCompleted(), "Checking off a milestone leaves shared status intact");
                var server = client.getSingleplayerServer();
                var player = client.player.getUUID();
                fixture = CompletableFuture.runAsync(() -> {
                    try {
                        var peer = server.getPlayerList().getPlayer(player);
                        var source = server.createCommandSourceStack().withPermission(4);
                        for (String title : List.of("PersonalOne", "PersonalTwo")) {
                            QuestServer.request(peer, QuestPayloads.Request.create(new QuestText(title, "")));
                        }
                        for (String title : List.of("AssignedOne", "AssignedTwo")) {
                            server.getCommands().getDispatcher().execute("questkeeper admin assign " + player + " " + title, source);
                        }
                    } catch (Exception failure) {
                        throw new IllegalStateException(failure);
                    }
                }, server);
            }
            case 20 -> {
                if (!fixture.isDone()) return false;
                fixture.join();
                if (titles(QuestKind.PERSONAL).size() != 2 || titles(QuestKind.ASSIGNED).size() != 2) return false;
                click(screen, button(screen, "Personal"));
                swapFirstTwo(screen);
            }
            case 21 -> {
                if (!titles(QuestKind.PERSONAL).equals(List.of("PersonalTwo", "PersonalOne"))) return false;
                check(true, "Player can drag to rearrange personal quests");
                click(screen, button(screen, "Assigned"));
                swapFirstTwo(screen);
            }
            case 22 -> {
                if (!titles(QuestKind.ASSIGNED).equals(List.of("AssignedTwo", "AssignedOne"))) return false;
                check(true, "Player can drag to rearrange assigned quests");
                check(ClientProbe.shown("MINE").equals(List.of("PersonalTwo", "PersonalOne", "AssignedTwo", "AssignedOne")),
                        "HUD follows the new order when both categories are visible");
                click(screen, button(screen, "Admin"));
            }
            case 23 -> {
                if (!named(screen, "AdminScreen") || rows(screen) == 0) return false;
                click(screen, button(screen, "Sort: Name"));
            }
            case 24 -> {
                if (!button(screen, "Sort: Last seen").active) return false;
                click(screen, button(screen, "Show: Everyone"));
            }
            case 25 -> {
                if (!button(screen, "Show: Last 30 days").active) return false;
                selectFirst(screen);
                click(screen, button(screen, "Open Profile"));
            }
            case 26 -> {
                if (rows(screen) != 2) return false;
                swapFirstTwo(screen);
            }
            case 27 -> {
                if (!titles(QuestKind.PERSONAL).equals(List.of("PersonalOne", "PersonalTwo"))
                        || !button(screen, "Edit").active) return false;
                check(true, "Admin can drag the personal quests in a player profile");
                click(screen, button(screen, "Assigned"));
            }
            case 28 -> {
                if (rows(screen) != 2) return false;
                swapFirstTwo(screen);
            }
            case 29 -> {
                if (!titles(QuestKind.ASSIGNED).equals(List.of("AssignedOne", "AssignedTwo"))) return false;
                check(true, "Admin can drag the assigned quests in a player profile");
                return true;
            }
            default -> throw new AssertionError("Unexpected admin audit step");
        }
        step++;
        ticks = 0;
        return false;
    }

    private static List<String> titles(QuestKind kind) throws Exception {
        return WorldAudit.quests().stream().filter(quest -> quest.kind() == kind).map(QuestView::title).toList();
    }

    private static void swapFirstTwo(Screen screen) {
        var list = widget(screen, AbstractSelectionList.class);
        double x = list.getRowRight() - 6;
        double start = list.getY() + 10;
        double end = list.getY() + 37;
        check(screen.mouseClicked(x, start, 0), "Quest grip accepts a mouse click");
        check(screen.mouseDragged(x, end, 0, 0, end - start), "Quest grip supports dragging to the next row");
        screen.mouseReleased(x, end, 0);
    }

    private static void dragToEnd(Screen screen, int row) {
        var list = widget(screen, AbstractSelectionList.class);
        double x = list.getRowRight() - 6;
        double start = list.getY() + 10 + row * 19;
        double end = list.getY() + list.getHeight() - 2;
        check(screen.mouseClicked(x, start, 0), "Admin quest grip accepts a mouse click");
        check(screen.mouseDragged(x, end, 0, 0, end - start), "Admin can drag the quest to the list edge");
        for (int i = 0; i < 50 && list.getScrollAmount() < list.getMaxScroll(); i++) screen.tick();
        check(list.getScrollAmount() == list.getMaxScroll(), "Dragging at the bottom scrolls to the final entry");
        screen.mouseReleased(x, end, 0);
    }

    private static void selectFirst(Screen screen) {
        var list = widget(screen, AbstractSelectionList.class);
        check(clickAt(screen, list.getRowLeft() + 8, list.getY() + 9), "Admin list row accepts selection");
    }

    private static void dragList(Screen screen) {
        var list = widget(screen, AbstractSelectionList.class);
        double x = list.getX() + list.getWidth() - 5;
        drag(screen, x, list.getY(), list.getHeight());
        check(list.getScrollAmount() == list.getMaxScroll() && list.getScrollAmount() > 0,
                "Dragged list scrollbar reaches the final quest");
    }

    private static void dragText(Screen screen, AbstractScrollWidget widget) throws Exception {
        drag(screen, widget.getX() + widget.getWidth() + 4, widget.getY(), widget.getHeight());
        var scroll = AbstractScrollWidget.class.getDeclaredMethod("scrollAmount");
        scroll.setAccessible(true);
        check((double) scroll.invoke(widget) > 0, "Drag scrollbar works in " + widget.getClass().getSimpleName());
    }

    private static void drag(Screen screen, double x, int top, int height) {
        double start = top + 5;
        double end = top + height + 12;
        check(screen.mouseClicked(x, start, 0), "Scrollbar accepts a click on its thumb");
        check(screen.mouseDragged(x, end, 0, 0, end - start), "Scrollbar accepts dragging outside its track");
        screen.mouseReleased(x, end, 0);
    }
}
