package dev.solmara.questprobe;

import dev.solmara.questkeeper.network.QuestPayloads;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractSelectionList;
import net.minecraft.client.gui.components.AbstractScrollWidget;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.EditBox;
import dev.solmara.questkeeper.client.DescriptionEditor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.lwjgl.glfw.GLFW;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.ArrayList;
import java.util.List;

final class GuiAudit {
    private final boolean baseline = System.getProperty("questprobe.guiAudit", "").equals("baseline");
    private int step;
    private int ticks;
    private CountDownLatch serverStarted;
    private CountDownLatch releaseServer;

    boolean tick(Minecraft client) throws Exception {
        if (++ticks > 450) {
            if (releaseServer != null) releaseServer.countDown();
            throw new AssertionError("GUI audit timed out at step " + step + ", screen " + client.screen);
        }
        Screen screen = client.screen;
        switch (step) {
            case 0 -> {
                if (screen != null) return false;
                client.getConnection().sendCommand("questkeeper");
                next();
            }
            case 1 -> {
                if (!named(screen, "JournalScreen") || !button(screen, "Add Quest").active) return false;
                click(screen, button(screen, "Add Quest"));
                next();
            }
            case 2 -> {
                if (!named(screen, "QuestForm")) return false;
                click(screen, button(screen, "Save"));
                check(named(client.screen, "QuestForm") && button(screen, "Save").active,
                        "A blank title keeps the form open without disabling Save");
                widget(screen, EditBox.class).setValue("Keyboard audit");
                widget(screen, DescriptionEditor.class).setValue("One\nTwo\nThree\nFour");
                if (!baseline) {
                    int oldWidth = screen.width;
                    int oldHeight = screen.height;
                    screen.resize(client, 320, 140);
                    var description = widget(screen, DescriptionEditor.class);
                    check(description.getY() + description.getHeight() < 140 - 43
                                    && description.getValue().equals("One\nTwo\nThree\nFour"),
                            "Compact edit form separates status and keeps the draft after resizing");
                    screen.resize(client, oldWidth, oldHeight);
                }
                stopServerBriefly(client);
                next();
            }
            case 3 -> {
                if (serverStarted.getCount() != 0) return false;
                try {
                    click(screen, button(screen, "Save"));
                    check(!button(screen, "Save").active, "Save is disabled while acknowledgement is pending");
                    var title = widget(screen, EditBox.class);
                    clickAt(screen, title.getX() + 6, title.getY() + 6);
                    screen.charTyped('X', 0);
                    regression(title.getValue().equals("Keyboard audit"), "Text remains frozen while saving");
                    if (!baseline) {
                        screen.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0);
                        check(client.screen == screen, "Esc waits for the save acknowledgement");
                    }
                } finally {
                    releaseServer.countDown();
                }
                next();
            }
            case 4 -> {
                if (!named(screen, "JournalScreen") || rows(screen) != 1) return false;
                AbstractSelectionList<?> list = widget(screen, AbstractSelectionList.class);
                clickAt(screen, list.getRowLeft() + 12, list.getY() + 9);
                screen.setFocused(widget(screen, Checkbox.class));
                screen.keyPressed(GLFW.GLFW_KEY_SPACE, 0, 0);
                next();
            }
            case 5 -> {
                var checkbox = widget(screen, Checkbox.class);
                if (!checkbox.active || !checkbox.selected()) return false;
                regression(screen.getFocused() == checkbox, "Completion acknowledgement preserves checkbox focus");
                if (baseline) screen.setFocused(checkbox);
                screen.keyPressed(GLFW.GLFW_KEY_SPACE, 0, 0);
                next();
            }
            case 6 -> {
                var checkbox = widget(screen, Checkbox.class);
                if (!checkbox.active || checkbox.selected()) return false;
                check(true, "Space can reopen the same quest after acknowledgement");
                injectSyncError();
                Button retry = optionalButton(screen, "Retry");
                regression(retry != null && retry.visible && retry.active, "Failed sync exposes an in-place Retry action");
                if (baseline) client.getConnection().sendCommand("questkeeper");
                else click(screen, retry);
                next();
            }
            case 7 -> {
                if (!button(screen, "Add Quest").active) return false;
                var notice = screen.getClass().getDeclaredField("notice");
                notice.setAccessible(true);
                regression(notice.get(screen).equals(""), "Successful resync clears the stale sync error");
                check(rows(screen) == 1, "Fresh snapshot restores the existing quest");
                var list = widget(screen, AbstractSelectionList.class);
                clickAt(screen, list.getRowLeft() + 12, list.getY() + 9);
                check(list.getFocused() != null, "Selected row receives keyboard navigation focus");
                client.getConnection().sendCommand("questkeeper");
                next();
            }
            case 8 -> {
                if (ticks < 10) return false;
                var list = widget(screen, AbstractSelectionList.class);
                regression(list.children().contains(list.getFocused()), "Snapshot keeps keyboard focus on a real quest row");
                int width = screen.width;
                int height = screen.height;
                screen.resize(client, 320, 140);
                var detail = widget(screen, AbstractScrollWidget.class);
                regression(detail.visible && detail.getY() + detail.getHeight() <= 140 - 44,
                        "Compact journal keeps the description readable inside its panel");
                screen.resize(client, width, height);
                if (!baseline) {
                    click(screen, button(screen, "Delete"));
                    check(named(client.screen, "ConfirmScreen"), "Delete opens a confirmation");
                    button(client.screen, "No").onPress();
                    check(named(client.screen, "JournalScreen") && rows(client.screen) == 1,
                            "Cancelling deletion preserves the currently selected quest");
                    checkPlanLayouts();
                }
                return true;
            }
            default -> throw new AssertionError(step);
        }
        return false;
    }

    private void stopServerBriefly(Minecraft client) {
        serverStarted = new CountDownLatch(1);
        releaseServer = new CountDownLatch(1);
        client.getSingleplayerServer().execute(() -> {
            serverStarted.countDown();
            try {
                releaseServer.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            }
        });
    }

    private static void injectSyncError() throws ReflectiveOperationException {
        var client = Class.forName("dev.solmara.questkeeper.client.QuestClient");
        var receive = client.getDeclaredMethod("receive", CustomPacketPayload.class);
        receive.setAccessible(true);
        receive.invoke(null, new QuestPayloads.Reply(QuestPayloads.Action.SYNC, "Test sync failure"));
    }

    private static void checkPlanLayouts() throws ReflectiveOperationException {
        var type = Class.forName("dev.solmara.questkeeper.client.HudLayout$Area");
        var construct = type.getDeclaredConstructor(int.class, int.class);
        construct.setAccessible(true);
        var fit = type.getDeclaredMethod("fitScale", double.class, int.class, int.class, int.class);
        fit.setAccessible(true);
        List<String> overlaps = new ArrayList<>();
        int cases = 0;
        for (int width : new int[]{140, 220, 320, 380, 640, 960}) {
            for (int bottom : new int[]{35, 44, 58, 89, 128, 170, 241, 400}) {
                Object area = construct.newInstance(width, bottom);
                for (int mine = 30; mine <= 140; mine += 11) {
                    for (int global = 30; global <= 140; global += 11) {
                        for (double scale : new double[]{0.6, 0.8, 1, 1.2, 1.4}) {
                            double fitted = (double) fit.invoke(area, scale, 162, mine + global, 5);
                            if (Math.ceil(mine * fitted) + Math.ceil(global * fitted) + 11 > bottom
                                    || Math.ceil(162 * fitted) > width - 12) {
                                overlaps.add(width + "x" + bottom + ", row heights " + mine + " and " + global + ": " + fitted);
                            }
                            cases++;
                        }
                    }
                }
            }
        }
        check(overlaps.isEmpty(), "HUD layout fits both default panels with a gap in " + cases
                + " cases" + (overlaps.isEmpty() ? "" : " first failure " + overlaps.getFirst()));
        var position = Class.forName("dev.solmara.questkeeper.client.HudSettings$Position");
        var box = Class.forName("dev.solmara.questkeeper.client.HudLayout$Bounds");
        var makePosition = position.getDeclaredConstructor(double.class, double.class);
        var makeBox = box.getDeclaredConstructor(int.class, int.class, int.class, int.class);
        var normalize = type.getDeclaredMethod("normalize", double.class, double.class, box, position);
        makePosition.setAccessible(true);
        makeBox.setAccessible(true);
        normalize.setAccessible(true);
        Object previous = makePosition.newInstance(0.42, 0.63);
        Object reduced = construct.newInstance(174, 76);
        Object bounded = makeBox.newInstance(6, 6, 162, 70);
        check(normalize.invoke(reduced, -50.0, 200.0, bounded, previous).equals(previous),
                "Dragging a panel with no room to move preserves its saved position");
    }

    private void next() {
        step++;
        ticks = 0;
    }

    private void regression(boolean condition, String label) {
        if (!condition && baseline) System.out.println("REPRO " + label);
        else check(condition, label);
    }

    static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
        System.out.println("PASS " + label);
    }

    static boolean named(Screen screen, String name) {
        return screen != null && screen.getClass().getSimpleName().equals(name);
    }

    static int rows(Screen screen) {
        return widget(screen, AbstractSelectionList.class).children().size();
    }

    static void click(Screen screen, AbstractWidget widget) {
        check(clickAt(screen, widget.getX() + widget.getWidth() / 2.0, widget.getY() + widget.getHeight() / 2.0),
                "Pressed " + widget.getMessage().getString());
    }

    static boolean clickAt(Screen screen, double x, double y) {
        boolean used = screen.mouseClicked(x, y, 0);
        screen.mouseReleased(x, y, 0);
        return used;
    }

    static Button button(Screen screen, String label) {
        Button match = optionalButton(screen, label);
        if (match == null) throw new AssertionError("No widget labeled " + label);
        return match;
    }

    private static Button optionalButton(Screen screen, String label) {
        return screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(item -> item.getMessage().getString().equals(label)).findFirst().orElse(null);
    }

    static <T> T widget(Screen screen, Class<T> type) {
        return screen.children().stream().filter(type::isInstance).map(type::cast).findFirst().orElseThrow();
    }
}
