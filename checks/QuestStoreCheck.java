package dev.solmara.questkeeper.server;

import dev.solmara.questkeeper.model.QuestKind;
import dev.solmara.questkeeper.model.QuestMove;
import dev.solmara.questkeeper.model.QuestText;
import dev.solmara.questkeeper.model.QuestView;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

public final class QuestStoreCheck {
    public static void main(String[] args) throws Exception {
        Path world = Path.of(args[0]);
        Path file = world.resolve("data/questkeeper.json");
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        QuestService quests = new QuestService(new QuestStore(file));
        QuestText text = new QuestText("Deliver a letter", "First line\nSecond line");
        QuestDefinition personal = quests.createPersonal(alice, text);
        QuestDefinition other = quests.createPersonal(alice, text);
        check(!personal.id().equals(other.id()), "Duplicate titles have different IDs");
        check(quests.journal(bob).isEmpty(), "Personal quest privacy");
        rejects(() -> quests.editPersonal(bob, personal.id(), text), "Another UUID cannot edit personal quests");
        rejects(() -> quests.removePersonal(bob, personal.id()), "Another UUID cannot delete personal quests");
        rejects(() -> quests.setCompleted(bob, personal.id(), true), "Another UUID cannot complete personal quests");
        quests.editPersonal(alice, personal.id(), new QuestText("Deliver the letter", text.description()));
        quests.setCompleted(alice, personal.id(), true);
        quests.setCompleted(alice, personal.id(), false);
        check(!view(quests, alice, personal.id()).completed(), "Personal completion can be reopened");
        quests.setCompleted(alice, personal.id(), true);

        QuestDefinition assigned = quests.createManaged(QuestKind.ASSIGNED, "Server", alice, text);
        QuestDefinition global = quests.createManaged(QuestKind.GLOBAL, "Server", null, text);
        check(quests.journal(bob).size() == 1, "Assigned quest privacy and global visibility");
        rejects(() -> quests.editPersonal(alice, assigned.id(), text), "Recipient cannot edit the assignment");
        rejects(() -> quests.removePersonal(alice, assigned.id()), "Recipient cannot delete the assignment");
        rejects(() -> quests.editPersonal(alice, global.id(), text), "Client cannot edit the global definition");
        rejects(() -> quests.requireManaged(personal.id()), "Admin commands exclude personal quests");
        rejects(() -> quests.setCompleted(alice, UUID.randomUUID(), true), "Unknown quest ID rejected");
        quests.setCompleted(alice, assigned.id(), true);
        rejects(() -> quests.setCompleted(alice, global.id(), true), "Players cannot check off a normal global");
        check(!view(quests, UUID.randomUUID(), global.id()).finished(), "New player sees incomplete global quest");
        quests.completeGlobal(global.id(), true);
        quests.editManaged(assigned.id(), "Deliver before dusk", null);
        quests.editManaged(global.id(), "Publish the letter", "");

        QuestService reopened = new QuestService(new QuestStore(file));
        check(view(reopened, alice, personal.id()).completed(), "Personal progress survives reload");
        check(view(reopened, alice, assigned.id()).completed(), "Assignment and progress survive reload");
        check(view(reopened, alice, global.id()).sharedCompleted() && view(reopened, bob, global.id()).sharedCompleted()
                        && !view(reopened, alice, global.id()).completed(), "Admin global status is shared after reload");
        check(view(reopened, alice, assigned.id()).description().equals(text.description())
                && view(reopened, alice, global.id()).description().isEmpty(), "Admin can preserve or clear a description");
        reopened.removePersonal(alice, other.id());
        reopened.removeManaged(assigned.id());
        reopened.removeManaged(global.id());
        check(reopened.journal(bob).isEmpty() && reopened.journal(alice).size() == 1,
                "Deletion removes definitions and associated progress");
        check(new QuestStore(file).data().progress().size() == 1, "Deleted progress does not survive reload");
        QuestDefinition milestone = reopened.createManaged(QuestKind.GLOBAL, "Server", null, text, true);
        reopened.setCompleted(alice, milestone.id(), true);
        check(view(reopened, alice, milestone.id()).completed() && !view(reopened, bob, milestone.id()).finished(),
                "Checking off a milestone affects the acting player");
        reopened.completeGlobal(milestone.id(), true);
        var afterMilestone = new QuestService(new QuestStore(file));
        check(view(afterMilestone, alice, milestone.id()).completed()
                        && !view(afterMilestone, bob, milestone.id()).completed()
                        && view(afterMilestone, bob, milestone.id()).sharedCompleted(),
                "A milestone keeps personal progress and the admin decision separate after reload");
        afterMilestone.completeGlobal(milestone.id(), false);
        check(!view(afterMilestone, bob, milestone.id()).finished() && view(afterMilestone, alice, milestone.id()).completed(),
                "Reopening a milestone preserves each player's own progress");
        rejects(() -> afterMilestone.editFromProfile(bob, personal.id(), text), "A profile cannot edit another profile");
        rejects(() -> afterMilestone.removeFromProfile(alice, milestone.id()), "Global deletion requires the global view");
        rejects(() -> new QuestText(" ", ""), "Blank title rejected");
        rejects(() -> new QuestText("x".repeat(101), ""), "Long title rejected");
        rejects(() -> new QuestText("Valid", "x".repeat(1001)), "Long description rejected");
        rejects(() -> new QuestText("Bad\u0000title", ""), "Control characters rejected");

        Path corrupt = world.resolve("data/corrupt.json");
        Files.writeString(corrupt, "{ broken");
        rejectsIo(() -> new QuestStore(corrupt), "Malformed save rejected");
        check(Files.readString(corrupt).equals("{ broken"), "Malformed save preserved byte for byte");
        Files.writeString(corrupt, "{\"format\":4,\"quests\":[],\"progress\":[]}");
        rejectsIo(() -> new QuestStore(corrupt), "Unknown data format rejected");

        Path failed = world.resolve("blocked/data.json");
        QuestService blocked = new QuestService(new QuestStore(failed));
        Files.writeString(failed.getParent(), "prevent directory creation");
        rejectsIo(() -> blocked.createPersonal(alice, text), "Unwritable save fails cleanly");
        check(blocked.journal(alice).isEmpty(), "Failed save never publishes the mutation");
        orderPersists(world, alice, bob);
        System.out.println("QUESTKEEPER_MODEL_PASSED");
    }

    private static void orderPersists(Path world, UUID alice, UUID bob) throws Exception {
        Path file = world.resolve("order.json");
        var quests = new QuestService(new QuestStore(file));
        var text = new QuestText("Duplicate title", "");
        UUID first = quests.createPersonal(alice, text).id();
        UUID other = quests.createPersonal(bob, text).id();
        UUID assigned = quests.createManaged(QuestKind.ASSIGNED, "GM", alice, text).id();
        UUID global = quests.createManaged(QuestKind.GLOBAL, "GM", null, text).id();
        UUID second = quests.createPersonal(alice, text).id();
        UUID assignedSecond = quests.createManaged(QuestKind.ASSIGNED, "GM", alice, text).id();
        UUID milestone = quests.createManaged(QuestKind.GLOBAL, "GM", null, text, true).id();
        quests.setCompleted(alice, assignedSecond, true);
        quests.reorderPlayer(alice, new QuestMove(second, first, false));
        quests.reorderPlayer(alice, new QuestMove(assigned, assignedSecond, true));
        rejects(() -> quests.reorderPlayer(alice, new QuestMove(global, milestone, true)),
                "Player cannot change shared global order");
        rejects(() -> quests.reorderPlayer(bob, new QuestMove(first, other, true)), "Player cannot move another player's quest");
        rejects(() -> quests.reorderPlayer(alice, new QuestMove(first, other, true)), "Foreign destination cannot alter order");
        rejects(() -> quests.reorderPlayer(alice, new QuestMove(first, assigned, true)), "Cannot move quests between tabs");
        rejects(() -> quests.reorderAdmin(bob, QuestKind.PERSONAL, new QuestMove(first, second, false)),
                "Admin profile and quest owner must match");
        quests.reorderAdmin(null, QuestKind.GLOBAL, new QuestMove(milestone, global, false));
        var reloaded = new QuestService(new QuestStore(file));
        check(reloaded.journal(alice).stream().map(QuestView::id).toList().equals(
                        List.of(second, assignedSecond, milestone, first, assigned, global))
                        && reloaded.journal(bob).stream().map(QuestView::id).toList().equals(List.of(other, milestone, global))
                        && view(reloaded, alice, assignedSecond).completed(),
                "Personal, assigned and shared order persist with progress and without changing other list slots");
    }

    private static QuestView view(QuestService service, UUID player, UUID quest) {
        return service.journal(player).stream().filter(entry -> entry.id().equals(quest)).findFirst().orElseThrow();
    }

    private static void rejects(Operation operation, String message) throws Exception {
        try {
            operation.run();
        } catch (IllegalArgumentException expected) {
            check(true, message);
            return;
        }
        throw new AssertionError(message);
    }

    private static void rejectsIo(Operation operation, String message) throws Exception {
        try {
            operation.run();
        } catch (IOException expected) {
            check(true, message);
            return;
        }
        throw new AssertionError(message);
    }

    private static void check(boolean passed, String message) {
        if (!passed) {
            throw new AssertionError(message);
        }
        System.out.println("PASS " + message);
    }

    @FunctionalInterface
    interface Operation {
        void run() throws Exception;
    }
}
