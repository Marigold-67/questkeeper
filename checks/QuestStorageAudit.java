package dev.solmara.questkeeper.server;

import dev.solmara.questkeeper.model.QuestKind;
import dev.solmara.questkeeper.model.QuestText;
import dev.solmara.questkeeper.model.QuestView;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

public final class QuestStorageAudit {
    private static final UUID[] PLAYERS = {
            UUID.fromString("a884c8e7-d862-4e8a-ad52-09a93698d9cd"),
            UUID.fromString("ca275c14-3e82-48d8-b7df-5e708ab353dd"),
            UUID.fromString("38554f50-de76-4ee3-8a01-fe2ef4c125a3")
    };
    private static final QuestText SHORT = new QuestText("Deliver a letter", "First line\nSecond line");
    private static final String VALID_EMPTY = "{\"format\":1,\"quests\":[],\"progress\":[]}";
    private static int assertions;

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        Files.createDirectories(root);
        if (args.length > 1 && args[1].equals("repro")) {
            reproduce(root);
            return;
        }
        if (args.length > 2 && args[1].equals("soak")) {
            soak(root, Integer.parseInt(args[2]));
            return;
        }
        if (args.length > 1 && args[1].equals("benchmark")) {
            benchmark(root);
            return;
        }
        corruptInputs(root);
        textBoundaries();
        visibilityMatrix(root);
        capacity(root);
        failureRecovery(root);
        for (long seed : new long[]{20261205L, 99173L, 0x6A55A00AL, 17L}) {
            randomized(root.resolve("oracle-" + seed + ".json"), seed, 900);
            System.out.println("PASS differential seed " + seed + ", 900 operations with periodic disk reload");
        }
        System.out.println("QUESTKEEPER_STORAGE_AUDIT_PASSED " + assertions + " assertions");
    }

    private static void soak(Path root, int minutes) throws Exception {
        if (minutes < 1 || minutes > 720) throw new IllegalArgumentException("Expected 1 to 720 soak minutes");
        long start = System.nanoTime();
        long duration = TimeUnit.MINUTES.toNanos(minutes);
        long previousReport = start;
        int rounds = 0;
        Path file = root.resolve("soak.json");
        do {
            long roundStart = System.nanoTime();
            Files.deleteIfExists(file);
            randomized(file, 20261205L + rounds, 240);
            rounds++;
            long elapsed = System.nanoTime() - start;
            if (System.nanoTime() - previousReport >= TimeUnit.SECONDS.toNanos(30)) {
                System.out.printf("PASS soak progress %ds, %d operations, %d assertions%n",
                        TimeUnit.NANOSECONDS.toSeconds(elapsed), rounds * 240, assertions);
                previousReport = System.nanoTime();
            }
            long pause = Math.min(TimeUnit.SECONDS.toNanos(5) - (System.nanoTime() - roundStart),
                    duration - elapsed);
            if (pause > 0) TimeUnit.NANOSECONDS.sleep(pause);
        } while (System.nanoTime() - start < duration);
        System.out.printf("QUESTKEEPER_SOAK_PASSED %ds, %d rounds, %d operations, %d assertions%n",
                TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - start), rounds, rounds * 240, assertions);
    }

    private static void reproduce(Path root) throws IOException {
        Path file = root.resolve("duplicate.json");
        Files.writeString(file, "{\"format\":1,\"quests\":[null],\"quests\":[],\"progress\":[]}");
        try {
            new QuestStore(file);
            System.out.println("REPRO duplicate quests key silently discarded the first list");
        } catch (IOException expected) {
            System.out.println("PASS duplicate quests key rejected");
        }
        Path format = root.resolve("duplicates-format.json");
        Files.writeString(format, "{\"format\":15,\"format\":1,\"quests\":[],\"progress\":[]}");
        try {
            new QuestStore(format);
            System.out.println("REPRO duplicate format key accepted the final revision number");
        } catch (IOException expected) {
            System.out.println("PASS duplicate format key rejected");
        }
    }

    private static void benchmark(Path root) throws Exception {
        for (int entries : new int[]{48, 300, 1200, 4800}) {
            Path file = root.resolve("benchmark-" + entries + ".json");
            var store = new QuestStore(file);
            var sample = new QuestStore.Data();
            QuestText text = new QuestText("Sample quest", ("A description with accented text \u00E9 and line breaks.\n").repeat(5));
            UUID firstQuest = null;
            for (int index = 0; index < entries; index++) {
                UUID id = new UUID(0x5EED, index + 1L);
                QuestKind kind = index < 48 ? QuestKind.GLOBAL : index % 2 == 0 ? QuestKind.ASSIGNED : QuestKind.PERSONAL;
                UUID owner = kind == QuestKind.GLOBAL ? null : new UUID(0xA11CE, index / 120 + 1L);
                String creator = kind == QuestKind.PERSONAL ? owner.toString() : "Benchmark";
                if (index == 0) firstQuest = id;
                sample.quests().put(id, new QuestDefinition(id, kind, text, creator, owner, 1, 1));
                if (index % 4 == 2 && owner != null) {
                    sample.progress().put(id, Map.of(owner, 1L));
                }
            }
            store.commit(sample);
            QuestService quests = new QuestService(store);
            for (int i = 0; i < 10; i++) quests.completeGlobal(firstQuest, i % 2 == 0);
            long[] durations = new long[100];
            for (int i = 0; i < durations.length; i++) {
                long before = System.nanoTime();
                quests.completeGlobal(firstQuest, i % 2 == 0);
                durations[i] = System.nanoTime() - before;
            }
            Arrays.sort(durations);
            System.out.printf(java.util.Locale.ROOT,
                    "BENCHMARK entries=%d bytes=%d samples=%d p50_ms=%.2f p95_ms=%.2f max_ms=%.2f%n",
                    entries, Files.size(file), durations.length, durations[49] / 1_000_000.0,
                    durations[94] / 1_000_000.0, durations[99] / 1_000_000.0);
        }
        System.out.println("QUESTKEEPER_STORAGE_BENCHMARK_PASSED");
    }

    private static void corruptInputs(Path root) throws Exception {
        UUID quest = UUID.fromString("ee97b8ae-ee54-4019-9f4e-4e04131422e7");
        String text = "{\"title\":\"An old quest\",\"description\":\"Previously saved\"}";
        String definition = "{\"id\":\"" + quest + "\",\"kind\":\"PERSONAL\",\"text\":" + text
                + ",\"createdBy\":\"" + PLAYERS[0] + "\",\"recipient\":\"" + PLAYERS[0]
                + "\",\"createdAt\":1,\"updatedAt\":1}";
        String progress = "{\"quest\":\"" + quest + "\",\"player\":\"" + PLAYERS[0] + "\",\"completedAt\":1}";
        Path golden = root.resolve("format-1.json");
        Files.writeString(golden, save(definition, progress));
        QuestService old = new QuestService(new QuestStore(golden));
        check(old.journal(PLAYERS[0]).equals(List.of(new QuestView(quest, QuestKind.PERSONAL,
                "An old quest", "Previously saved", true))), "Released format-1 save is readable");
        old.editPersonal(PLAYERS[0], quest, SHORT);
        check(new QuestService(new QuestStore(golden)).journal(PLAYERS[0]).getFirst().completed(),
                "Upgrading and editing a format-1 world preserves progress");
        UUID global = UUID.randomUUID();
        UUID milestone = UUID.randomUUID();
        UUID assigned = UUID.randomUUID();
        String oldGlobal = "{\"id\":\"" + global + "\",\"kind\":\"GLOBAL\",\"text\":" + text
                + ",\"createdBy\":\"GM\",\"createdAt\":1,\"updatedAt\":1}";
        String oldMilestone = oldGlobal.replace(global.toString(), milestone.toString())
                .replace("\"updatedAt\":1", "\"updatedAt\":1,\"milestone\":true,\"sharedCompletedAt\":1");
        String oldAssigned = definition.replace(quest.toString(), assigned.toString()).replace("PERSONAL", "ASSIGNED");
        String playerGlobal = progress.replace(quest.toString(), global.toString());
        String assignedProgress = progress.replace(quest.toString(), assigned.toString());
        Path legacy = root.resolve("format-2.json");
        Files.writeString(legacy, save(String.join(",", definition, oldAssigned, oldGlobal, oldMilestone),
                String.join(",", progress, assignedProgress, playerGlobal,
                        playerGlobal.replace(PLAYERS[0].toString(), PLAYERS[1].toString())))
                .replace("\"format\":1", "\"format\":2"));
        var migratedStore = new QuestStore(legacy);
        var migrated = new QuestService(migratedStore);
        var views = migrated.journal(PLAYERS[0]);
        check(views.get(0).completed() && views.get(1).completed() && !views.get(2).finished()
                        && views.get(3).sharedCompleted() && !views.get(3).completed(),
                "Format 2 keeps personal, assigned and shared milestone status while clearing global checkmarks");
        check(migratedStore.data().progressFor(global).isEmpty()
                        && migrated.journal(PLAYERS[1]).getFirst().id().equals(global)
                        && !migrated.journal(PLAYERS[1]).getFirst().finished(),
                "The existing global reopens for every player");
        migrated.setCompleted(PLAYERS[0], milestone, true);
        check(new QuestStore(legacy).data().progressFor(milestone).containsKey(PLAYERS[0])
                        && new QuestStore(legacy).data().progressFor(global).isEmpty()
                        && Files.readString(legacy).contains("\"format\": 3"),
                "Format 3 saves milestone checkmarks and discards migrated global checkmarks");
        System.out.println("PASS legacy format-2 migration and separate milestone progress");
        String[] invalid = {
                "", "null", "[]", "{}", VALID_EMPTY + " false", VALID_EMPTY.substring(0, VALID_EMPTY.length() - 1),
                "{\"format\":4,\"quests\":[],\"progress\":[]}",
                save(oldGlobal, playerGlobal).replace("\"format\":1", "\"format\":3"),
                save(oldMilestone, progress.replace(quest.toString(), milestone.toString()))
                        .replace("\"format\":1", "\"format\":2"),
                "{\"format\":0,\"quests\":[],\"progress\":[]}",
                "{\"format\":1,\"quests\":null,\"progress\":[]}",
                "{\"format\":1,\"quests\":[],\"progress\":{}}",
                "{\"format\":1,\"quests\":[null],\"quests\":[],\"progress\":[]}",
                "{\"format\":2,\"format\":1,\"quests\":[],\"progress\":[]}",
                "{\"format\":1,\"quests\":[],\"progress\":[null],\"progress\":[]}",
                save("null", ""), save("", "null"), save(definition + "," + definition, ""),
                save(definition, progress + "," + progress), save("", progress),
                save(definition, progress.replace(PLAYERS[0].toString(), PLAYERS[1].toString())),
                save(definition, progress.replace("\"completedAt\":1", "\"completedAt\":0")),
                save(definition.replace("\"updatedAt\":1", "\"updatedAt\":0"), ""),
                save(definition.replace("PERSONAL", "UNKNOWN"), ""),
                save(definition.replace("PERSONAL", "GLOBAL"), ""),
                save(definition.replace("\"recipient\":\"" + PLAYERS[0] + "\"", "\"recipient\":null"), ""),
                save(definition.replace("\"createdBy\":\"" + PLAYERS[0] + "\"", "\"createdBy\":\"someone-else\""), ""),
                save(definition.replace("\"createdBy\":", "\"createdBy\":\"ignored\",\"createdBy\":"), ""),
                save(definition.replace("\"title\":", "\"title\":\"discarded\",\"title\":"), ""),
                save(definition, progress.replace("\"completedAt\":", "\"completedAt\":2,\"completedAt\":"))
        };
        Path input = root.resolve("invalid.json");
        for (String data : invalid) {
            Files.writeString(input, data);
            mustFailIo(() -> new QuestStore(input));
            check(Files.readString(input).equals(data), "Unreadable input left exactly as supplied");
        }
        System.out.println("PASS " + invalid.length + " corrupt and incompatible file cases");
    }

    private static String save(String definitions, String progress) {
        return "{\"format\":1,\"quests\":[" + definitions + "],\"progress\":[" + progress + "]}";
    }

    private static void textBoundaries() {
        String emoji = new String(Character.toChars(0x1F98A));
        for (String value : List.of("x", "\u00E9", "\u4E07", emoji)) {
            String title = value.repeat(QuestText.TITLE_LIMIT / value.length());
            String desc = value.repeat(QuestText.DESCRIPTION_LIMIT / value.length());
            check(new QuestText(title, desc).description().equals(desc), "Boundary text accepted without loss");
            mustReject(() -> new QuestText(title + "x", desc));
            mustReject(() -> new QuestText(title, desc + "x"));
        }
        for (String title : List.of("", " ", "\r\n\t", "a\u0000b", "a\tb", "a\nb", "a\u0085b",
                "a\u00A7b", "a\uD800b", "a\uDC00b")) {
            mustReject(() -> new QuestText(title, ""));
        }
        for (String text : List.of("\u0000", "\u0009", "\u007F", "\u0085", "\u00A7", "\uD800", "\uDC00")) {
            mustReject(() -> new QuestText("Title", text));
        }
        check(new QuestText("  \u00E9  ", "A\r\nB\rC\nD").equals(new QuestText("\u00E9", "A\nB\nC\nD")),
                "Whitespace and line breaks normalized");
        System.out.println("PASS ASCII, accented, CJK, supplementary Unicode, length and control-character cases");
    }

    private static void visibilityMatrix(Path root) throws Exception {
        QuestService quests = new QuestService(new QuestStore(root.resolve("matrix.json")));
        List<QuestDefinition> entries = List.of(quests.createPersonal(PLAYERS[0], SHORT),
                quests.createManaged(QuestKind.ASSIGNED, "GM", PLAYERS[0], SHORT),
                quests.createManaged(QuestKind.GLOBAL, "GM", null, SHORT));
        for (QuestDefinition entry : entries) {
            for (UUID player : PLAYERS) {
                boolean visible = entry.kind() == QuestKind.GLOBAL || player.equals(PLAYERS[0]);
                boolean author = entry.kind() == QuestKind.PERSONAL && player.equals(PLAYERS[0]);
                check(quests.journal(player).stream().anyMatch(row -> row.id().equals(entry.id())) == visible,
                        "Visibility matches role");
                if (visible && entry.kind() != QuestKind.GLOBAL) {
                    quests.setCompleted(player, entry.id(), true);
                    check(quests.view(entry, player).completed(), "Visible quest can be completed");
                    quests.setCompleted(player, entry.id(), false);
                    check(!quests.view(entry, player).completed(), "Visible quest can be reopened");
                } else {
                    mustReject(() -> quests.setCompleted(player, entry.id(), true));
                }
                if (author) {
                    quests.editPersonal(player, entry.id(), SHORT);
                } else {
                    mustReject(() -> quests.editPersonal(player, entry.id(), SHORT));
                    mustReject(() -> quests.removePersonal(player, entry.id()));
                }
            }
            if (entry.kind() == QuestKind.PERSONAL) {
                mustReject(() -> quests.editManaged(entry.id(), SHORT.title(), SHORT.description()));
                mustReject(() -> quests.removeManaged(entry.id()));
            } else {
                quests.editManaged(entry.id(), "Edited", null);
                check(quests.progress(entry).isEmpty(), "Reopened quests excluded from admin progress");
            }
        }
        System.out.println("PASS quest kind, actor, visibility, completion, editing and deletion matrix");
    }

    private static void capacity(Path root) throws Exception {
        Path file = root.resolve("capacity.json");
        QuestService quests = new QuestService(new QuestStore(file));
        for (QuestKind kind : QuestKind.values()) {
            List<UUID> added = new ArrayList<>();
            for (int i = 0; i < 100; i++) {
                added.add(create(quests, kind, PLAYERS[0], SHORT).id());
            }
            mustReject(() -> create(quests, kind, PLAYERS[0], SHORT));
            if (kind != QuestKind.GLOBAL) {
                check(create(quests, kind, PLAYERS[1], SHORT).recipient().equals(PLAYERS[1]), "Capacity isolated by player");
            }
            if (kind == QuestKind.PERSONAL) quests.removePersonal(PLAYERS[0], added.getFirst());
            else quests.removeManaged(added.getFirst());
            check(!create(quests, kind, PLAYERS[0], SHORT).id().equals(added.getFirst()), "Deletion frees one slot");
        }
        var reopened = new QuestService(new QuestStore(file));
        check(reopened.journal(PLAYERS[0]).size() == 300, "Largest supported journal survives reload");
        check(reopened.journal(PLAYERS[1]).size() == 102 && reopened.journal(PLAYERS[2]).size() == 100,
                "Other journals include their own quotas and the same globals");
        System.out.println("PASS 99/100/101 capacity, duplicate names, freed slots and 300-entry journal");
    }

    private static void failureRecovery(Path root) throws Exception {
        Path folder = root.resolve("failure");
        Path file = folder.resolve("data.json");
        var quests = new QuestService(new QuestStore(file));
        UUID personal = quests.createPersonal(PLAYERS[0], SHORT).id();
        UUID global = quests.createManaged(QuestKind.GLOBAL, "GM", null, SHORT).id();
        byte[] before = Files.readAllBytes(file);
        Path old = folder.resolve("saved.data");
        Files.move(file, old);
        Files.createDirectory(file);
        Files.writeString(file.resolve("obstruction"), "Simulated failure of atomic replacement");
        mustFailIo(() -> quests.createPersonal(PLAYERS[0], SHORT));
        mustFailIo(() -> quests.editPersonal(PLAYERS[0], personal, new QuestText("Changed", "")));
        mustFailIo(() -> quests.removePersonal(PLAYERS[0], personal));
        mustFailIo(() -> quests.completeGlobal(global, true));
        check(quests.journal(PLAYERS[0]).equals(List.of(new QuestView(personal, QuestKind.PERSONAL, SHORT.title(),
                SHORT.description(), false), new QuestView(global, QuestKind.GLOBAL, SHORT.title(), SHORT.description(),
                false))), "All failed mutations leave the running store unchanged");
        check(Arrays.equals(Files.readAllBytes(old), before), "Last good save survives replacement failure");
        try (var files = Files.list(folder)) {
            check(files.noneMatch(path -> path.getFileName().toString().endsWith(".tmp")), "Failed writes clean up temp files");
        }
        Files.delete(file.resolve("obstruction"));
        Files.delete(file);
        Files.move(old, file);
        quests.completeGlobal(global, true);
        byte[] completed = Files.readAllBytes(file);
        quests.completeGlobal(global, true);
        quests.editPersonal(PLAYERS[0], personal, SHORT);
        check(Arrays.equals(completed, Files.readAllBytes(file)), "Idempotent operations leave the save byte-for-byte unchanged");
        var reloaded = new QuestService(new QuestStore(file));
        check(reloaded.journal(PLAYERS[0]).getLast().sharedCompleted(), "Retry works and persists after recovering disk path");
        System.out.println("PASS failed replacement, clean rollback, retry and idempotent writes");
    }

    private static void randomized(Path file, long seed, int count) throws Exception {
        Random random = new Random(seed);
        QuestService quests = new QuestService(new QuestStore(file));
        Map<UUID, Expected> oracle = new LinkedHashMap<>();
        for (int i = 0; i < count; i++) {
            UUID actor = PLAYERS[random.nextInt(PLAYERS.length)];
            QuestText text = new QuestText("Quest " + random.nextInt(8), "Line " + i + "\nSecond line");
            int action = oracle.isEmpty() ? 0 : random.nextInt(6);
            if (action == 0) {
                QuestKind kind = QuestKind.values()[random.nextInt(QuestKind.values().length)];
                QuestDefinition created = create(quests, kind, actor, text);
                oracle.put(created.id(), new Expected(kind, kind == QuestKind.GLOBAL ? null : actor, text));
            } else {
                UUID chosen = new ArrayList<>(oracle.keySet()).get(random.nextInt(oracle.size()));
                Expected expected = oracle.get(chosen);
                QuestService current = quests;
                switch (action) {
                    case 1 -> {
                        boolean completed = random.nextBoolean();
                        if (expected.kind == QuestKind.GLOBAL && random.nextBoolean()) {
                            quests.completeGlobal(chosen, completed);
                            expected.shared = completed;
                        } else if (expected.visible(actor) && expected.kind != QuestKind.GLOBAL) {
                            quests.setCompleted(actor, chosen, completed);
                            if (completed) expected.done.put(actor, true); else expected.done.remove(actor);
                        } else mustReject(() -> current.setCompleted(actor, chosen, completed));
                    }
                    case 2 -> {
                        if (expected.kind == QuestKind.PERSONAL && expected.visible(actor)) {
                            quests.editPersonal(actor, chosen, text);
                            expected.text = text;
                        } else mustReject(() -> current.editPersonal(actor, chosen, text));
                    }
                    case 3 -> {
                        if (expected.kind == QuestKind.PERSONAL && expected.visible(actor)) {
                            quests.removePersonal(actor, chosen);
                            oracle.remove(chosen);
                        } else mustReject(() -> current.removePersonal(actor, chosen));
                    }
                    case 4 -> {
                        if (expected.kind != QuestKind.PERSONAL) {
                            quests.editManaged(chosen, text.title(), text.description());
                            expected.text = text;
                        } else mustReject(() -> current.editManaged(chosen, text.title(), text.description()));
                    }
                    case 5 -> {
                        if (expected.kind != QuestKind.PERSONAL) {
                            quests.removeManaged(chosen);
                            oracle.remove(chosen);
                        } else mustReject(() -> current.removeManaged(chosen));
                    }
                    default -> throw new AssertionError(action);
                }
            }
            if (i % 7 == 0) {
                quests = new QuestService(new QuestStore(file));
            }
            for (UUID player : PLAYERS) {
                check(quests.journal(player).equals(oracle.entrySet().stream()
                                .filter(entry -> entry.getValue().visible(player))
                                .map(entry -> entry.getValue().view(entry.getKey(), player)).toList()),
                        "Oracle divergence for seed " + seed + " at operation " + i);
            }
        }
    }

    private static QuestDefinition create(QuestService quests, QuestKind kind, UUID actor, QuestText text)
            throws IOException {
        return switch (kind) {
            case PERSONAL -> quests.createPersonal(actor, text);
            case ASSIGNED -> quests.createManaged(kind, "GM", actor, text);
            case GLOBAL -> quests.createManaged(kind, "GM", null, text);
        };
    }

    private static void mustReject(Checked operation) {
        try {
            operation.run();
            throw new AssertionError("Expected validation rejection");
        } catch (IllegalArgumentException expected) {
            assertions++;
        } catch (IOException unexpected) {
            throw new AssertionError(unexpected);
        }
    }

    private static void mustFailIo(Checked operation) throws Exception {
        try {
            operation.run();
            throw new AssertionError("Expected I/O failure");
        } catch (IOException expected) {
            assertions++;
        }
    }

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }

    @FunctionalInterface
    private interface Checked {
        void run() throws IOException;
    }

    private static final class Expected {
        private final QuestKind kind;
        private final UUID owner;
        private final Map<UUID, Boolean> done = new LinkedHashMap<>();
        private QuestText text;
        private boolean shared;

        private Expected(QuestKind kind, UUID owner, QuestText text) {
            this.kind = kind;
            this.owner = owner;
            this.text = text;
        }

        private boolean visible(UUID player) {
            return owner == null || owner.equals(player);
        }

        private QuestView view(UUID id, UUID player) {
            return new QuestView(id, kind, text.title(), text.description(), done.containsKey(player), false, shared);
        }
    }
}
