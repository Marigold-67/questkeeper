# Questkeeper

A manual quest journal and customizable on-screen quest tracker for Minecraft multiplayer and roleplay servers.

Questkeeper helps players keep track of their own tasks while giving server administrators tools to assign private quests and manage shared objectives. It is designed for player-driven adventures, stories, and community events: **quests are created and managed by people**, rather than automatically triggered by gameplay events.

**Current version:** `0.2.2-alpha`  
**Minecraft:** 1.21.1  
**Mod loader:** NeoForge 21.1.250 (21.1.x)  
**Java:** 21  
**Installation:** Server and participating clients

This is an early alpha. Features and interfaces may change, and bugs are possible.

## Features at a glance

- **Personal quests:** Create and organize your own tasks and mark them complete.
- **Assigned quests:** Server staff can privately assign quests to individual players.
- **Global objectives:** Admins can publish objectives with a single shared completion status.
- **Milestones:** Shared objectives that also let each player track their own progress.
- **Quest journal:** View descriptions, edit personal entries, format text, and reorder lists.
- **Customizable HUD:** Move and resize quest panels, choose colors, and hide individual quests from the on-screen tracker.
- **Admin tools:** Manage player quests, shared objectives, and progress through an in-game panel or commands.
- **Persistent progress:** Quest records are saved in the world and retained across server restarts.

## Installation and first steps

1. Install `questkeeper-1.21.1-0.2.2-alpha.jar` in the `mods` folder of your NeoForge **server and participating clients**.
2. Start or restart Minecraft and the server.
3. Press **K** to open the quest journal, or use `/questkeeper` in chat.
4. Open **Personal** and select **Add Quest** to create your first entry.

You can change the **Open Quest Journal** keybind under **Options → Controls → Key Binds → Questkeeper**.

Questkeeper has no mandatory additional mod dependencies. If you also use **RpEssentials**, admin command suggestions can recognize its online player nicknames; RpEssentials is optional.

## Understanding quest types

| Type | Who creates or manages it? | Who can mark progress? |
|---|---|---|
| **Personal** | Player (and admins) | The player (and admins) |
| **Assigned** | Admins assign it to a player | The assigned player (and admins) |
| **Global** | Admins | Only admins change the shared status |
| **Milestone** | Admins | Each player can mark **My progress**; admins control the overall shared status |

Normal Global quests are **not automatically completed** when a player finishes something. Administrators decide when their shared status changes. Milestones keep individual player checkmarks separate from the shared status.

Completed entries remain in their respective journal tabs, so you can still review them or reopen them where permitted.

## Using the journal

Open the journal with **K** or `/questkeeper`.

- **Personal:** Add, edit, complete, reopen, or remove your own quests.
- **Assigned:** Read assigned quest descriptions and update your own completion checkmarks.
- **Global:** See shared objectives, including milestone progress where available.
- **Reordering:** Drag the three-line handle beside a **Personal** or **Assigned** quest. The order follows your player account and is reflected in the HUD. Admins can also reorder quests from the admin panel.
- **Scrolling:** Use the mouse wheel, drag the scrollbar, or click the scrollbar track. Dragging works even without a mouse wheel.

### Descriptions and formatting

The description editor supports **Bold**, **Italic**, **Color**, **Bullets**, **Numbered**, and **Preview** controls. It also recognizes simple formatting such as:

```text
**bold**
*italic*
***bold and italic***
[pink]colored text[/pink]
- bullet point
1. numbered entry
```

Formatting characters count toward the description length limit. A quest title can contain up to **100 characters** and a description up to **1,000 characters**.

## Customize the quest HUD

In the journal, select **Edit HUD**. Drag the **My Quests** and **Global Quests** panels to reposition them. The editor also lets you adjust panel width, scale, background opacity, colors, and the number of visible rows.

| Setting | Default | Range or options |
|---|---|---|
| Quest HUD | On | On / Off |
| My Quests panel | On | On / Off |
| Global Quests panel | On | On / Off |
| Show completed | Off | On / Off |
| Scale | 100% | 60–140% |
| Width | 100% | 75–250% |
| Maximum rows | 5 | 1–10 per section |
| Style | Classic | Classic, Parchment, Midnight, and additional color themes |
| Opacity | 100% | 0–100% |

The HUD is a **read-only tracker** while playing; quest changes are made in the journal. Empty sections stay hidden during gameplay but remain movable in the HUD editor.

To exclude one specific quest from your on-screen tracker, select it in the journal and choose **Hide HUD**. This does not delete the quest. **Show HUD** restores it. Individual HUD visibility and layout preferences are stored locally for that Minecraft client instance.

## Server administration

Admins with Minecraft permission level **2 or higher** can select **Admin** in the journal or use `/questkeeper admin`.

The admin panel lets staff:

- View players who are online or have previously joined, including offline players recorded by the server's roster.
- Inspect and edit a player's Personal and Assigned quests.
- Assign quests privately to individual players.
- Add and manage Global quests and Milestones.
- Complete or reopen shared objectives for everyone.
- Reorder shared quests for all players.

Player searches support account names and UUIDs. Online RpEssentials nicknames are also supported when that mod is installed. A previously seen player without a cached account name may be shown by UUID until they join again.

### Admin commands

All `/questkeeper admin ...` management commands require permission level 2 or higher. Management commands also work from the server console.

| Command | Purpose |
|---|---|
| `/questkeeper` | Open your own journal |
| `/questkeeper admin` | Open the admin panel |
| `/questkeeper admin assign <player-or-uuid> <title> [description]` | Assign a private quest |
| `/questkeeper admin global add <title> [description]` | Create a Global objective |
| `/questkeeper admin global milestone <title> [description]` | Create a Milestone |
| `/questkeeper admin list [page]` | List quests and their IDs |
| `/questkeeper admin edit <quest> <title> [description]` | Change a quest title and optionally its description |
| `/questkeeper admin remove <quest>` | Remove an assignment or global objective |
| `/questkeeper admin status <quest> [page]` | Show shared status or assigned progress |
| `/questkeeper admin status <quest> player <player-or-uuid>` | Check one player's relevant progress |
| `/questkeeper admin complete <quest>` | Complete a Global or Milestone for everyone |
| `/questkeeper admin reopen <quest>` | Reopen a Global or Milestone for everyone |

Use **double quotes** around multi-word titles and descriptions, and quote each separately. For example:

```mcfunction
/questkeeper admin assign Alex "Deliver the Supplies" "Bring the supplies to the village workshop."
/questkeeper admin global add "Restore the Lighthouse" "Investigate why the beacon went dark."
/questkeeper admin global milestone "Explore the Ruins" "Record what you discover inside."
/questkeeper admin complete "Restore the Lighthouse"
```

For an existing quest, you can reference its **exact title**, its **full UUID**, or a **unique eight-character ID**. If multiple quests have the same title, use the ID. Commands provide tab completion where applicable. When editing a quest, omit the description to keep its current value, or use `""` to clear it.

### Current limits

Questkeeper currently supports up to **100 Personal quests per player**, **100 Assigned quests per recipient**, and **100 Global definitions**. Minecraft's in-game command field may be too short for lengthy descriptions; use the server console where appropriate.

## Updating, data, and backups

Questkeeper stores its world data on the server:

- `<world>/data/questkeeper.json` — Quest definitions and progress.
- `<world>/data/questkeeper_roster.dat` — Remembered players and account names.

Client-side HUD settings are saved separately in `config/questkeeper-hud.properties` in the Minecraft instance.

**Back up your world before updating**, especially when upgrading from an earlier alpha. Version `0.2.2-alpha` preserves existing data from `0.2.1-alpha`. When upgrading from `0.2.0-alpha` or older, quest data is migrated to a newer format: normal Globals start **In progress** for everyone, while existing milestone and personal/assigned progress is preserved. The next successful save writes the updated format.

If a journal sync fails, select **Retry**. If a save fails, Questkeeper keeps the editable draft so you can try again. A malformed or unsupported world save is left untouched; review server logs and restore a known-good backup with the server stopped.

## Current limitations and testing

Questkeeper is still in alpha development. The current build has undergone isolated NeoForge client, server, storage, and user-interface checks, including tests for quest privacy, admin permissions, persistence, scrolling, and player roster behavior. **Live testing with separate networked clients is still ongoing.**

Questkeeper is a manual tracking tool. It does not automatically award completion based on Minecraft events, add NPC quest-givers, or generate quests by itself.

See [TESTING.md](TESTING.md) for detailed verification notes and the remaining test coverage limitations.

## Building from source

Use **JDK 21**. The project includes the Gradle wrapper (Gradle 8.10.2) and targets NeoForge 21.1.250.

```sh
./gradlew build
```

On Windows, run `gradlew.bat build`. The compiled JAR will be in `build/libs/`.

An optional offline build helper is available for environments with an existing Minecraft dependency cache:

```sh
python tools/build_offline.py --minecraft-install "/path/to/launcher/Install" --java-home "/path/to/jdk-21"
```

## License

Questkeeper is licensed under the [GNU General Public License v3.0 only](LICENSE) (`GPL-3.0-only`). See [COPYRIGHT](COPYRIGHT) for copyright and attribution information.
