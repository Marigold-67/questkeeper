package dev.solmara.questprobe;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractSelectionList;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.EditBox;
import dev.solmara.questkeeper.client.DescriptionEditor;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

import java.io.Reader;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;

@Mod(value = "questkeeperprobe", dist = Dist.CLIENT)
public final class ClientProbe {
    private static final String LONG_ASSIGNMENT = "Research the caves under the lighthouse";
    private int step;
    private int ticks;
    private CompletableFuture<Void> seed;
    private final GuiAudit audit = new GuiAudit();
    private final WorldAudit worlds = new WorldAudit();
    private final WriteFailureAudit failures = new WriteFailureAudit();
    private final RateLimitAudit rateLimit = new RateLimitAudit();
    private final CapacityAudit capacity = new CapacityAudit();
    private final RpCommandAudit rpCommands = new RpCommandAudit();
    private final AdminAudit admin = new AdminAudit();

    public ClientProbe() {
        NeoForge.EVENT_BUS.addListener(this::tick);
    }

    private void tick(ClientTickEvent.Post event) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.getConnection() == null || step < 0) {
            return;
        }
        try {
            if (++ticks > 260) {
                throw new AssertionError("Timed out at client probe step " + step + ", screen " + client.screen);
            }
            String auditMode = System.getProperty("questprobe.guiAudit", "");
            if (auditMode.equals("upgrade")) {
                if (WorldAudit.upgrade(client)) finish(client, true);
            } else if (auditMode.equals("beta-network") || auditMode.equals("beta-upgrade")) {
                testBetaUpgrade(client, auditMode.equals("beta-network"));
            } else if (auditMode.equals("rp-commands")) {
                if (rpCommands.tick(client)) finish(client, true);
            } else if (auditMode.equals("admin")) {
                if (admin.tick(client)) finish(client, true);
                ticks = 0;
            } else if (auditMode.equals("capacity")) {
                if (capacity.tick(client)) finish(client, true);
                ticks = 0;
            } else if (auditMode.equals("rate-limit")) {
                if (rateLimit.tick(client)) finish(client, true);
                ticks = 0;
            } else if (auditMode.equals("write-failure")) {
                if (failures.tick(client)) finish(client, true);
                ticks = 0;
            } else if (auditMode.equals("worlds")) {
                if (worlds.tick(client)) finish(client, true);
                ticks = 0;
            } else if (!auditMode.isEmpty()) {
                if (audit.tick(client)) finish(client, true);
                ticks = 0;
            } else if (Boolean.getBoolean("questprobe.pack")) {
                testPack(client);
            } else if (Boolean.getBoolean("questprobe.restart")) {
                afterRestart(client);
            } else {
                test(client);
            }
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.out.println("QUESTKEEPER_CLIENT_FAILED");
            finish(client, false);
        }
    }

    private void testPack(Minecraft client) {
        if (step == 0 && ticks >= 20) {
            System.out.println("PASS Copied modpack started and joined the isolated world");
            if (Boolean.getBoolean("questprobe.packControl")) {
                finish(client, true);
                return;
            }
            client.getConnection().sendCommand("questkeeper");
            next();
        } else if (step == 1 && screen(client, "JournalScreen") && button(client.screen, "Add Quest").active) {
            System.out.println("PASS Journal opens and syncs inside the copied modpack");
            finish(client, true);
        }
    }

    private void testBetaUpgrade(Minecraft client, boolean dedicated) throws Exception {
        if (step == 0 && (boolean) WorldAudit.journal("ready")) {
            if (dedicated) {
                if (client.getConnection().getOnlinePlayers().size() < 2) return;
                check(client.getSingleplayerServer() == null, "Two independent clients joined the dedicated server over TCP");
            }
            boolean owner = client.player.getGameProfile().getName().equals("QuestProbe");
            var quests = WorldAudit.quests();
            var globals = quests.stream().filter(quest -> quest.kind().name().equals("GLOBAL")).toList();
            check(globals.size() == 14 && globals.getLast().title().equals("ScrollQuest0"),
                    "Alpha global definitions and order survived the upgrade");
            var milestone = globals.getFirst();
            check(milestone.title().equals("Find the Cure") && milestone.milestone()
                    && milestone.sharedCompleted() && milestone.completed() == owner,
                    "The Alpha milestone retains shared completion and the original player's checkmark");
            var privateTitles = quests.stream().filter(quest -> !quest.kind().name().equals("GLOBAL"))
                    .map(dev.solmara.questkeeper.model.QuestView::title).toList();
            check(privateTitles.equals(owner ? List.of("PersonalOne", "PersonalTwo", "AssignedOne", "AssignedTwo") : List.of()),
                    "Alpha personal and assigned quests retain order and recipient privacy");
            client.getConnection().sendCommand("questkeeper");
            next();
        } else if (step == 1 && screen(client, "JournalScreen") && button(client.screen, "Add Quest").active) {
            check(true, "Journal opens and syncs from the server");
            if (dedicated) next();
            else finish(client, true);
        } else if (step == 2 && ticks >= 60) {
            finish(client, true);
        }
    }

    private void test(Minecraft client) throws Exception {
        switch (step) {
            case 0 -> {
                if (client.screen != null) return;
                check(client.getConnection().hasChannel(dev.solmara.questkeeper.network.QuestPayloads.Request.TYPE.id()),
                        "NeoForge negotiates the required Questkeeper channels");
                check(client.options.keyMappings.length > 0 && java.util.Arrays.stream(client.options.keyMappings)
                        .anyMatch(key -> key.getName().equals("key.questkeeper.journal")), "Configurable journal keybind registered");
                KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_K));
                next();
            }
            case 1 -> {
                if (!screen(client, "JournalScreen") || !button(client.screen, "Add Quest").active) return;
                check(true, "K opens the journal with initial synchronized data");
                click(client.screen, button(client.screen, "Add Quest"));
                next();
            }
            case 2 -> {
                if (!screen(client, "QuestForm")) return;
                widget(client.screen, EditBox.class).setValue("Bring feathers");
                widget(client.screen, DescriptionEditor.class).setValue("First line\nSecond line");
                click(client.screen, button(client.screen, "Save"));
                next();
            }
            case 3 -> {
                if (!screen(client, "JournalScreen") || rows(client.screen) != 1) return;
                check(true, "The form creates a personal quest through the real connection");
                select(client.screen);
                click(client.screen, widget(client.screen, Checkbox.class));
                next();
            }
            case 4 -> {
                Checkbox checkbox = widget(client.screen, Checkbox.class);
                if (!checkbox.active || !checkbox.selected()) return;
                check(shown("MINE").isEmpty(), "Completing a quest removes it from the active HUD");
                click(client.screen, button(client.screen, "Edit HUD"));
                click(client.screen, button(client.screen, "Completed: Off"));
                check(shown("MINE").equals(List.of("Bring feathers")), "Show completed restores completed HUD rows");
                click(client.screen, button(client.screen, "Completed: On"));
                click(client.screen, button(client.screen, "Done"));
                click(client.screen, widget(client.screen, Checkbox.class));
                next();
            }
            case 5 -> {
                Checkbox checkbox = widget(client.screen, Checkbox.class);
                if (!checkbox.active || checkbox.selected()) return;
                check(shown("MINE").equals(List.of("Bring feathers")), "Reopening a quest restores the active HUD row");
                click(client.screen, button(client.screen, "Edit Quest"));
                next();
            }
            case 6 -> {
                if (!screen(client, "QuestForm")) return;
                check(widget(client.screen, DescriptionEditor.class).getValue().equals("First line\nSecond line"),
                        "Multiline description round trips through storage and networking");
                widget(client.screen, EditBox.class).setValue("Deliver feathers to Zoee");
                click(client.screen, button(client.screen, "Save"));
                next();
            }
            case 7 -> {
                if (!screen(client, "JournalScreen") || !shown("MINE").equals(List.of("Deliver feathers to Zoee"))) return;
                check(true, "Editing a personal quest updates the HUD from a server delta");
                seed = new CompletableFuture<>();
                var server = client.getSingleplayerServer();
                String player = client.player.getGameProfile().getName();
                server.execute(() -> {
                    try {
                        var commands = server.getCommands().getDispatcher();
                        var source = server.createCommandSourceStack().withPermission(4);
                        commands.execute("questkeeper admin assign " + player + " \"" + LONG_ASSIGNMENT + "\"", source);
                        commands.execute("questkeeper admin global add \"Investigate Cave Star\"", source);
                        seed.complete(null);
                    } catch (Exception failure) {
                        seed.completeExceptionally(failure);
                    }
                });
                next();
            }
            case 8 -> {
                if (!seed.isDone()) return;
                seed.join();
                if (shown("MINE").size() != 2 || shown("GLOBAL").size() != 1) return;
                var assignedHudTitle = shown("MINE").getLast();
                check(assignedHudTitle.startsWith("Research the caves") && !assignedHudTitle.equals(LONG_ASSIGNMENT),
                        "A long assigned title truncates at default width without an admin prefix");
                check(shown("GLOBAL").equals(List.of("Investigate Cave Star")), "Global Quests updates without polling");
                click(client.screen, button(client.screen, "Assigned"));
                select(client.screen);
                check(!button(client.screen, "Edit Quest").visible && !button(client.screen, "Delete").visible,
                        "Assigned journal tab hides editing controls");
                click(client.screen, button(client.screen, "Hide HUD"));
                check(rows(client.screen) == 1 && shown("MINE").equals(List.of("Deliver feathers to Zoee")),
                        "Hiding an assignment keeps it in the journal and removes only its own HUD row");
                click(client.screen, button(client.screen, "Show HUD"));
                check(shown("MINE").size() == 2, "Showing a hidden quest restores its HUD row immediately");
                click(client.screen, button(client.screen, "Edit HUD"));
                next();
            }
            case 9 -> {
                if (!screen(client, "HudEditor")) return;
                Screen screen = client.screen;
                click(screen, button(screen, "My Quests: On"));
                check(shown("MINE").isEmpty() && shown("GLOBAL").size() == 1, "Only My Quests can be hidden");
                click(screen, button(screen, "My Quests: Off"));
                click(screen, button(screen, "Global Quests: On"));
                check(shown("MINE").size() == 2 && shown("GLOBAL").isEmpty(), "Only Global Quests can be hidden");
                click(screen, button(screen, "Global Quests: Off"));
                click(screen, button(screen, "Quest HUD: On"));
                check(shown("MINE").isEmpty() && shown("GLOBAL").isEmpty(), "Master HUD toggle hides both sections");
                click(screen, button(screen, "Quest HUD: Off"));
                slide(screen, "Max rows", 0.0);
                check(shown("MINE").size() == 1 && (int) call(call(panel("MINE", 380, 200, false), "content"), "extra") == 1,
                        "Max rows caps visible quests and retains the overflow count");
                slide(screen, "Max rows", 4.0 / 9);
                check(shown("MINE").size() == 2, "Increasing max rows restores visible quests");
                slide(screen, "Scale", .25);
                var baseline = panel("MINE", 380, 200, false);
                check(bounds(baseline)[2] == 130, "HUD scale slider changes drawn panel width");
                var narrow = panel("MINE", 155, 200, false);
                slide(screen, "Width", .60);
                var wider = panel("MINE", 380, 200, false);
                check(bounds(wider)[2] == 234 && bounds(wider)[3] == bounds(baseline)[3]
                                && call(wider, "scale").equals(call(baseline, "scale"))
                                && shown("MINE").contains(LONG_ASSIGNMENT),
                        "Width reveals the full assigned title without changing text scale");
                var clamped = panel("MINE", 155, 200, false);
                check(bounds(clamped)[0] + bounds(clamped)[2] <= 149
                                && bounds(clamped)[3] == bounds(narrow)[3]
                                && call(clamped, "scale").equals(call(narrow, "scale")),
                        "Widening at a compact GUI size stays on screen and keeps text scale and row height");
                drag(screen, "MINE", 20, 20);
                click(screen, button(screen, "Reset Positions"));
                int[] reset = bounds(panel("MINE", screen.width, screen.height - 70, true));
                check(reset[0] + reset[2] == screen.width - 6,
                        "Reset Positions restores the default anchors");
                drag(screen, "MINE", 12, 16);
                drag(screen, "GLOBAL", 55, 74);
                check(bounds(panel("MINE", screen.width, screen.height - 70, true))[0] < 30
                        && bounds(panel("GLOBAL", screen.width, screen.height - 70, true))[0] > 45,
                        "The HUD editor moves the panels independently");
                next();
            }
            case 10 -> {
                if (ticks == 4) {
                    takeScreenshot(client, "hud-classic.png");
                    click(client.screen, button(client.screen, "Style: Classic"));
                    click(client.screen, button(client.screen, "Parchment"));
                } else if (ticks == 8) {
                    takeScreenshot(client, "hud-parchment.png");
                    click(client.screen, button(client.screen, "Style: Parchment"));
                    click(client.screen, button(client.screen, "Pink"));
                    slide(client.screen, "Opacity", .45);
                }
                if (ticks < 12) return;
                takeScreenshot(client, "edit-hud.png");
                check(button(client.screen, "Style: Pink").active, "Color palette applies the selected HUD theme");
                click(client.screen, button(client.screen, "Done"));
                Properties prefs = preferences(client);
                String mineX = prefs.getProperty("my.x");
                String globalX = prefs.getProperty("global.x");
                check(mineX != null && globalX != null && !mineX.equals(globalX), "HUD editor saves distinct local positions");
                check(prefs.getProperty("scale").equals("80") && prefs.getProperty("maxRows").equals("5"),
                        "HUD preferences save scale and maximum visible rows");
                check(prefs.getProperty("width").equals("180"), "HUD preferences save the independent width");
                check(prefs.getProperty("style").equals("pink") && prefs.getProperty("opacity").equals("45"),
                        "Selected color theme and opacity are saved");
                int originalWidth = client.getWindow().getGuiScaledWidth();
                var toggled = client.options.guiScale();
                toggled.set(1);
                client.resizeDisplay();
                var area = client.getWindow();
                check(originalWidth != area.getGuiScaledWidth(), "Minecraft applied a different GUI scale");
                for (String section : List.of("MINE", "GLOBAL")) {
                    int[] box = bounds(panel(section, area.getGuiScaledWidth(), area.getGuiScaledHeight() - 70, false));
                    check(box[0] >= 0 && box[1] >= 0 && box[0] + box[2] <= area.getGuiScaledWidth()
                                    && box[1] + box[3] <= area.getGuiScaledHeight(),
                            section + " HUD panel stays reachable after changing GUI scale");
                }
                click(client.screen, button(client.screen, "Close"));
                next();
            }
            case 11 -> {
                if (client.screen != null || ticks < 5) return;
                check(client.mouseHandler.isMouseGrabbed(), "Normal gameplay retains mouse control with the HUD visible");
                takeScreenshot(client, "gameplay-hud.png");
                client.getConnection().sendCommand("questkeeper");
                next();
            }
            case 12 -> {
                if (!screen(client, "JournalScreen")) return;
                check(true, "The server fallback command opens the journal on the client");
                select(client.screen);
                click(client.screen, button(client.screen, "Delete"));
                next();
            }
            case 13 -> {
                if (!screen(client, "ConfirmScreen")) return;
                click(client.screen, button(client.screen, "Yes"));
                next();
            }
            case 14 -> {
                if (!screen(client, "JournalScreen") || rows(client.screen) != 0 || !shown("MINE").equals(
                        List.of(LONG_ASSIGNMENT))) return;
                check(true, "Deleting a personal quest updates the journal and HUD");
                finish(client, true);
            }
            default -> throw new AssertionError("Unexpected client probe step");
        }
    }

    private void afterRestart(Minecraft client) throws Exception {
        if (shown("GLOBAL").isEmpty()) return;
        var prefs = preferences(client);
        check(prefs.getProperty("my.x") != null && prefs.getProperty("global.x") != null, "Positions remain in the local file");
        var settingsAccessor = Class.forName("dev.solmara.questkeeper.client.QuestClient").getDeclaredMethod("settings");
        settingsAccessor.setAccessible(true);
        Object actualSettings = settingsAccessor.invoke(null);
        var theme = actualSettings.getClass().getDeclaredField("theme");
        theme.setAccessible(true);
        check(theme.get(actualSettings).toString().equals("PINK") && prefs.getProperty("opacity").equals("45"),
                "HUD theme and opacity are reapplied after client restart");
        check(shown("MINE").equals(List.of(LONG_ASSIGNMENT)) && prefs.getProperty("width").equals("180")
                        && bounds(panel("MINE", 380, 200, false))[2] == 234,
                "The wider HUD and plain assigned title are restored after client restart");
        check(shown("GLOBAL").equals(List.of("Investigate Cave Star")), "Global quest synchronizes after client restart");
        int width = client.getWindow().getGuiScaledWidth();
        int bottom = client.getWindow().getGuiScaledHeight() - 70;
        for (String section : List.of("MINE", "GLOBAL")) {
            String key = section.equals("MINE") ? "my" : "global";
            int[] box = bounds(panel(section, width, bottom, false));
            int x = 6 + (int) Math.round(Double.parseDouble(prefs.getProperty(key + ".x")) * (width - 12 - box[2]));
            int y = 6 + (int) Math.round(Double.parseDouble(prefs.getProperty(key + ".y")) * (bottom - 6 - box[3]));
            check(box[0] == x && box[1] == y, section + " saved position is reapplied after restarting Minecraft");
        }
        finish(client, true);
    }

    private static void drag(Screen screen, String section, int x, int y) throws Exception {
        int[] box = bounds(panel(section, screen.width, screen.height - 70, true));
        int fromX = box[0] + 3;
        int fromY = box[1] + 3;
        check(screen.mouseClicked(fromX, fromY, 0), "Editor accepts drag for " + section);
        screen.mouseDragged(x + 3, y + 3, 0, x + 3 - fromX, y + 3 - fromY);
        screen.mouseReleased(x + 3, y + 3, 0);
    }

    private static Properties preferences(Minecraft client) throws Exception {
        Properties result = new Properties();
        try (Reader reader = Files.newBufferedReader(client.gameDirectory.toPath().resolve("config/questkeeper-hud.properties"))) {
            result.load(reader);
        }
        return result;
    }

    static List<String> shown(String section) throws Exception {
        Object panel = panel(section, 380, 155, false);
        if (panel == null) return List.of();
        var rows = (List<?>) call(call(panel, "content"), "rows");
        List<String> labels = new ArrayList<>();
        for (Object row : rows) {
            labels.add((String) call(row, "label"));
        }
        return labels;
    }

    private static Object panel(String section, int width, int bottom, boolean preview) throws Exception {
        var client = Class.forName("dev.solmara.questkeeper.client.QuestClient");
        var getHud = client.getDeclaredMethod("hud");
        getHud.setAccessible(true);
        Object hud = getHud.invoke(null);
        var area = Class.forName("dev.solmara.questkeeper.client.HudLayout$Area");
        var constructor = area.getDeclaredConstructor(int.class, int.class);
        constructor.setAccessible(true);
        var method = hud.getClass().getDeclaredMethod("panels", area, boolean.class);
        method.setAccessible(true);
        for (Object panel : (List<?>) method.invoke(hud, constructor.newInstance(width, bottom), preview)) {
            if (call(panel, "section").toString().equals(section)) return panel;
        }
        return null;
    }

    private static int[] bounds(Object panel) throws Exception {
        Object box = call(panel, "bounds");
        return new int[]{(int) call(box, "x"), (int) call(box, "y"), (int) call(box, "width"), (int) call(box, "height")};
    }

    private static Object call(Object object, String method) throws Exception {
        var accessor = object.getClass().getDeclaredMethod(method);
        accessor.setAccessible(true);
        return accessor.invoke(object);
    }

    private static void takeScreenshot(Minecraft client, String filename) {
        Screenshot.grab(client.gameDirectory, filename, client.getMainRenderTarget(),
                message -> System.out.println(message.getString()));
    }

    private static boolean screen(Minecraft client, String name) {
        return client.screen != null && client.screen.getClass().getSimpleName().equals(name);
    }

    private static Button button(Screen screen, String text) {
        return screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(button -> button.getMessage().getString().equals(text)).findFirst().orElseThrow();
    }

    private static <T> T widget(Screen screen, Class<T> type) {
        return screen.children().stream().filter(type::isInstance).map(type::cast).findFirst().orElseThrow();
    }

    private static int rows(Screen screen) {
        return widget(screen, AbstractSelectionList.class).children().size();
    }

    private static void select(Screen screen) {
        var list = widget(screen, AbstractSelectionList.class);
        int x = list.getRowLeft() + 10;
        int y = list.getY() + 9;
        check(screen.mouseClicked(x, y, 0), "Quest row accepts selection");
        screen.mouseReleased(x, y, 0);
    }

    private static void click(Screen screen, AbstractWidget widget) {
        double x = widget.getX() + widget.getWidth() / 2.0;
        double y = widget.getY() + widget.getHeight() / 2.0;
        check(screen.mouseClicked(x, y, 0), "Widget accepts input " + widget.getMessage().getString());
        screen.mouseReleased(x, y, 0);
    }

    private static void slide(Screen screen, String label, double fraction) {
        var slider = screen.children().stream().filter(AbstractSliderButton.class::isInstance)
                .map(AbstractSliderButton.class::cast).filter(widget -> widget.getMessage().getString().startsWith(label))
                .findFirst().orElseThrow();
        double x = slider.getX() + 4 + fraction * (slider.getWidth() - 8);
        double y = slider.getY() + slider.getHeight() / 2.0;
        check(screen.mouseClicked(x, y, 0), "Slider accepts input " + label);
        screen.mouseReleased(x, y, 0);
    }

    private static void check(boolean passed, String name) {
        if (!passed) throw new AssertionError(name);
        System.out.println("PASS " + name);
    }

    private void next() {
        step++;
        ticks = 0;
    }

    private void finish(Minecraft client, boolean passed) {
        step = -1;
        if (passed) System.out.println("QUESTKEEPER_CLIENT_PASSED");
        client.stop();
    }
}
