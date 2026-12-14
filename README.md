# Questkeeper 0.2.3-beta.1

Questkeeper adds a manual quest journal and a movable quest tracker to Minecraft. Write private quests, receive assignments from server staff, and follow shared objectives. Players and administrators record completion through the journal and admin panel.

## Install

1. Use Minecraft Java Edition **1.21.1**, **Java 21**, and **NeoForge 21.1.250** or a later **21.1.x** build. NeoForge 21.1.250 is the build baseline. See [TESTING.md](TESTING.md) for verified configurations.
2. With Minecraft and the server stopped, remove the old Questkeeper JAR and put `questkeeper-1.21.1-0.2.3-beta.1.jar` in the server's and each participating client's `mods` folder. A single-player instance only needs its own copy.
3. Start Minecraft. Press **K** or run **`/questkeeper`** to open the journal.

Before updating, stop the server and back up your world, including the two Questkeeper files under **Storage and backups**. Back up your local HUD preferences if you want to carry them over to another client instance. Quest definitions, completion, order, and HUD preferences use the same formats as 0.2.2-alpha. The Beta adds optional activity timestamps to the player roster and updates the network protocol. Use the same Beta JAR on both sides.

For upgrades from 0.2.0-alpha or earlier, normal Globals start **In progress** for everyone. Existing milestone decisions and progress on personal and assigned quests carry over. The next quest save writes the migrated format.

If the journal reports a sync failure, use **Retry** to request a fresh copy. A save error leaves your draft editable.

## Player guide

| Tab | What you can do |
|---|---|
| **Personal** | Select **Add Quest**, enter a title and optional description, and save. Select an entry to read, edit, or delete it. |
| **Assigned** | Read and check off private quests an administrator assigns to your Minecraft account. |
| **Global** | Follow the shared status of normal global quests. For milestones, use **My progress** to check off your own work. |

Select a row to read its description. Use **Completed** for a personal or assigned quest and **My progress** for a milestone. Click the checkbox again to clear your checkmark. Only admins can close or reopen a normal Global for everyone. Admins can also close a milestone for everyone while each player keeps their own progress. The journal keeps completed quests in their original tabs. You can rebind **Open Quest Journal** in **Options → Controls → Key Binds → Questkeeper** if K is already in use.

Drag the scrollbar on the right of a long list or description, or click its track to jump. The scroll wheel still works.

To reorder a quest in **Personal** or **Assigned**, grab the three-line handle on the right of its row. Drop it at the line that appears between quests. Holding the handle near the top or bottom scrolls the list. The order follows your account across devices and is reflected in the HUD.

### Format descriptions

Select text in the description box and use **Bold**, **Italic**, or **Color**. **Bullets** and **Numbered** format the selected lines. **Preview** shows the result before you save. The editor supports `**bold**`, `*italic*`, `***both***`, and named colors such as `[pink]text[/pink]`. Start a line with `- ` for a bullet or `1. ` for a numbered entry. Formatting characters count toward the description limit.

### Quest HUD

Click **Edit HUD** in the journal. Drag the outlined **My Quests** and **Global Quests** panels to either side of the screen. **My Quests** shows personal and assigned quest titles. Use **Width** to make room for longer titles in both panels. **Scale** adjusts the text and overall panel size. The HUD fits the chosen width to the available screen space. Click **Style** to preview a different palette. **Reset Positions** puts both panels back in the upper right, with Global Quests below My Quests. **Done** or Esc saves the settings and returns to the journal.

| Setting | Default | Available values |
|---|---|---|
| Quest HUD | On | On or Off |
| My Quests | On | On or Off |
| Global Quests | On | On or Off |
| Completed | Off | Show or hide completed entries |
| Scale | 100% | 60–140% |
| Width | 100% | 75-250% of the default panel width |
| Max rows | 5 | 1–10 per section |
| Style | Classic | Classic, Parchment, Midnight, Pink, Purple, Blue, Cyan, Green, Yellow, Orange, Red, Brown, Gray, White, or Black |
| Opacity | 100% | 0–100% for panel backgrounds and borders |

The HUD shows titles and an overflow count when more quests are available. It is read-only during gameplay and hides while a screen is open. With the default settings, completing a quest removes it from the tracker and reopening it brings it back. An empty section stays hidden during gameplay and remains movable in the editor.

Select a quest and click **Hide HUD** to keep it out of your tracker. It remains in the journal. **Show HUD** restores it. This preference is saved on your client.

## Admin panel

Open the journal and click **Admin**, or run `/questkeeper admin`. The panel requires Minecraft permission level 2 or higher.

- **Players** lists online players, past visitors with a player save or remembered login, and offline accounts with quest records. Search by account name, online RP nickname, or UUID. Older visitors whose names are missing from the server's profile cache appear by UUID until they join again. Select a row and click **Open Profile**.
- Click **Sort: Name** to switch to **Last seen**. Online players come first, followed by the most recently active offline players. Click **Show: Everyone** to switch to **Last 30 days**. The filter keeps online players and offline players last seen in the past 30 days. Older player saves can supply an estimated date. A player with no recorded date stays searchable under **Everyone**.
- A **Player Profile** shows the player's personal quests, assignments, and milestone checkmarks alongside shared Global statuses. Admins can edit or remove personal and assigned quests, and use **Assign** to create a new assignment.
- Under **Manage Globals**, use **Add Global** for an admin-only objective or **Add Milestone** to let players record individual progress. Select either kind and use **Complete** or **Reopen** to change its shared status. Deletion and shared status changes ask for confirmation.
- Drag the same row handles in a player's **Personal** or **Assigned** profile tab to organize their list. Drag a row in **Manage Globals** to set the order for everyone. Normal Globals and Milestones share that list.

## Administrator commands

Every `admin` command requires Minecraft **permission level 2 or higher**. The server console supports all management commands. Press **Tab** at the player argument to pick an online account or a unique RpEssentials nickname. Put multi-word titles and descriptions in separate pairs of double quotes. For a quest reference, enter its exact title, the displayed eight-character ID if unique, or its full UUID. Tab suggests unique titles and shows the quest name when hovering over UUID suggestions. If titles collide, click the displayed ID in command output to copy the full UUID.

| Command | Purpose |
|---|---|
| `/questkeeper` | Open your own journal. Available to any player. |
| `/questkeeper admin` | Open the in-game admin panel. |
| `/questkeeper admin assign <player-or-uuid> <title> [description]` | Assign a quest privately. Use an online account name, a unique nickname, or a UUID. |
| `/questkeeper admin global add <title> [description]` | Publish an objective with one status controlled by admins. |
| `/questkeeper admin global milestone <title> [description]` | Publish an objective that also lets each player check off their own progress. |
| `/questkeeper admin list [page]` | List assigned and global quests with their IDs. |
| `/questkeeper admin edit <quest> <title> [description]` | Replace the title and optionally the description. Omit the description to keep it. Pass `""` to clear it. |
| `/questkeeper admin remove <quest>` | Revoke an assignment or remove a global quest and its completion records. |
| `/questkeeper admin status <quest> [page]` | Show an assignment's progress or a shared quest status. For milestones, also show how many players checked it off. |
| `/questkeeper admin status <quest> player <player-or-uuid>` | Check a player's assigned quest or milestone checkmark. |
| `/questkeeper admin complete <quest>` | Complete a Global or Milestone for everyone. |
| `/questkeeper admin reopen <quest>` | Reopen a Global or Milestone for everyone. |

```text
/questkeeper admin assign Alice "Investigate the Letter" "Find out who delivered it to the village."
/questkeeper admin assign "Harbor Keeper" "Meet at the docks" "Bring the reply."
/questkeeper admin global add "Investigate the Research Facility" "Explore its connection to the spreading disease."
/questkeeper admin global milestone "Find the Cure" "Coordinate the search for a cure."
/questkeeper admin complete "Find the Cure"
```

Use the UUID that the Minecraft server recognizes for an offline player. Exact account names take priority over nicknames. If multiple online players share a nickname, choose one of their account names from the suggestions. Questkeeper requires no additional mods. RpEssentials integration is optional and nickname suggestions use online players. The Beta permits up to 100 personal quests per player, 100 assigned quests per recipient, and 100 global definitions. Titles and descriptions are limited to 100 and 1,000 characters respectively. Use the server console for an admin command longer than Minecraft's 256-character in-game chat field.

## Storage and backups

- Server definitions and completion records are stored in `<world>/data/questkeeper.json`. Include this file when backing up or moving the world.
- The player roster, remembered account names, and recorded activity timestamps are stored in `<world>/data/questkeeper_roster.dat`.
- Each successful mutation saves the world data using atomic file replacement. A malformed or unsupported save is left untouched and Questkeeper reports the error in the server log. Restore a known good copy with the server stopped.
- Local HUD preferences are stored in `config/questkeeper-hud.properties` inside the client instance. They apply across worlds and servers in that instance.

The roster can estimate activity for an older visitor from the last modification time of their Minecraft player save. Restoring or copying player saves may affect that estimate. Future logins and logouts record activity directly. Sorting and filtering apply to the current admin panel session.

## Build from source

Use JDK 21. The Gradle wrapper pins Gradle 8.10.2. The project pins NeoForge 21.1.250 using ModDevGradle.

```sh
./gradlew build
```

On Windows, run `gradlew.bat build`. Look for the release JAR in `build/libs/`. The offline build uses Python 3, the matching JDK, and an existing Minecraft Launcher-style cache.

```sh
python tools/build_offline.py --minecraft-install "/path/to/launcher/Install" --java-home "/path/to/jdk-21"
```

See [TESTING.md](TESTING.md) for runtime coverage, known issues, compatibility limits, and check instructions.

## License

Questkeeper is licensed under [GPL-3.0-only](LICENSE). See [COPYRIGHT](COPYRIGHT) for attribution.
