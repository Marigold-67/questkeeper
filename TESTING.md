# Questkeeper verification

## 0.2.3-beta.1 release verification

The Beta adds admin player-list sorting and a rolling 30-day activity filter. The installation tests used Minecraft 1.21.1 and Microsoft OpenJDK 21.0.7 on Windows. The test worlds and modpack were isolated copies.

| Area | Result |
|---|---|
| Dedicated startup and restart | Passed on NeoForge 21.1.250 and 21.1.268. The probes verified that dedicated startup loaded no Questkeeper client classes. |
| Admin roster | Both dedicated probes verified saved-player discovery, name changes by UUID, visitors without quests, exclusion of profile-cache-only records, and admin permissions. Online players sort first. The recent filter includes a 7-day-old visitor, excludes a 31-day-old visitor and an unknown date, and works with UUID search. A recently active offline visitor with no quests remains visible after a restart. |
| Dedicated multiplayer | On both 21.1.250 and 21.1.268, two independent graphical clients connected over localhost TCP. Each opened a synchronized journal. Both received the shared Global/Milestone state and only the owner received the private lists and original milestone checkmark. The test copy used offline-mode UUIDs and the quest file kept all records through shutdown. |
| Player journal and HUD | The 21.1.250 graphical audit covered creation, editing, deletion, checkmarks, hide/show per quest, both movable panels, width, scale, color, opacity, game input, and persistence after restarting Minecraft. |
| Admin GUI and ordering | The 21.1.268 graphical audit exercised both new player-list controls, player-profile management, assignment edits and removal, formatting controls, draggable scrollbars, and reordering in all three quest categories. It confirmed the normal Global has no player checkbox and a Milestone retains its personal checkbox. |
| Modpack and nicknames | The Beta launched and opened a synchronized journal in an isolated copy of the previously tested modpack on 21.1.268. A separate 21.1.268 probe with RpEssentials verified that the client could select a nickname suggestion and assign a multi-word quest. |
| Save and file compatibility | A byte-for-byte copy of a real 0.2.2-alpha quest save loaded on 21.1.268 with entries, order, and progress intact. The saved milestone's shared completion and the original player's checkmark both appeared in the journal. The original-format roster retained its existing account name and recorded both Beta client visits in the separate TCP test. |
| Data protection | The model and storage suites passed, including 12,967 storage assertions. They cover permissions, text and capacity limits, old data formats, 30 corrupt or unsupported file cases, failed writes, rollback, and 3,600 randomized operations with periodic reload. The HUD preference audit also passed. |

### Compatibility and limits

- Both sides of a multiplayer connection require the Beta. It uses network protocol 4. The alpha uses protocol 3.
- Older saved-player dates are estimates based on file modification times. An offline player with no recorded date stays visible under **Everyone**.
- The live Solmara server and world, Linux deployment, Microsoft-authenticated multiplayer across separate machines, and the Intel Iris 6100 Mac remain unverified. CurseForge approval, app listing, and export require checking after upload.

### Build and distribution

The release JAR was compiled with JDK 21 against cached Minecraft 1.21.1 and NeoForge 21.1.250 libraries using the included offline builder. The Gradle wrapper is included for ordinary development. Gradle 8.10.2 started from a checksum-verified distribution, but Gradle could not resolve the ModDevGradle plugin in this environment. The plugin metadata was available from NeoForge's Maven repository.

The JAR and source ZIP passed archive integrity checks. The version and GPL-3.0-only metadata match the release, and the JAR contains the same complete LICENSE and COPYRIGHT files as the source. A rebuild from the extracted source ZIP produces the identical JAR.

Release JAR SHA-256 `ea1c0faf78138d76c0b8d0a75181d1e561454ddd5cb2a3b907b23ad75d261b6d`.

## 0.2.2-alpha admin player roster

- The dedicated fixture reproduced the missing offline entries on 0.2.1-alpha. On 0.2.2-alpha, the same search showed previously saved players with and without cached account names. A cached account from outside the world was excluded.
- The dedicated fixture also verified that a visitor with no quest records stays visible after logout and restart. Rejoining with a changed account name updated the existing UUID's row. Admin permission still governs access.
- The graphical admin panel audit and model and storage regressions passed in isolated Minecraft 1.21.1 / NeoForge 21.1.250 instances. The 48 client and network class files match 0.2.1-alpha byte for byte.

Release JAR SHA-256 `c77e45bfa5ec01f32110b7b4fbcbff4988f03912828ae70003f35b1edfa30370`.

## 0.2.1-alpha quest ordering and completion

- The format-2 migration fixture retained normal Global quest definitions, cleared their former player checkmarks, and preserved completed milestones and personal and assigned progress. Saving and reopening the migrated file retained the new state.
- The dedicated fixture checked that player requests cannot mark normal Globals complete, admins can complete and reopen them for everyone, and the shared state persists after restart.
- The graphical journal showed a read-only status for a normal Global and a working **My progress** checkbox for a milestone. The dedicated fixture also verified that a player's milestone checkmark leaves another player's progress unchanged. The storage tests verified that admins can reopen a milestone while retaining each player's checkmark.
- The graphical tests dragged Personal and Assigned quests in the player journal and reordered the shared Global list by holding the pointer at the bottom to scroll. The HUD followed the updated order. Dedicated tests verified that a player cannot move a global or another player's quest, and that staff can rearrange a profile's assigned quests without exposing them to other players. The storage fixture reloaded all three orders with progress intact.

These checks ran in isolated Minecraft 1.21.1 / NeoForge 21.1.250 instances. A playtest on the live Solmara server is pending.

Release JAR SHA-256 `38e9ea1a5874016d4919cab099d53b191c6638756b2debf0d48406b91b949899`.

## 0.2.0-alpha admin, milestone, and journal update

| Area | Verified in isolation |
|---|---|
| Admin panel | The graphical client opened a player profile, assigned a quest, edited it, and confirmed removal. The dedicated fixture verified that non-admin requests return no private profile records and cannot edit quests. Admin edits update the recipient without sending a private delta to other players. |
| Commands | Titles, full UUIDs, and unique eight-character IDs resolve existing quests. Duplicate titles are rejected as command references and remain valid as quest names. Existing nickname and quoted arguments passed their regression checks. |
| Global quests | Regular globals retain individual progress and completion counts. A milestone has one shared status. The server blocks ordinary completion and unauthorized admin requests. Completion and reopening reach both players, and the shared state survives a world data reload. |
| Journal editor | The graphical form applied bold, italics, pink text, bullets, and numbering to a selection. The preview rendered the expected style and the formatted description synchronized through the in-process connection. |
| Scrollbars | Dragging the right-hand thumb reached the bottom of the admin and player journal lists. The description editor, preview, and journal detail pane also scrolled without a wheel. |
| HUD | The **Hide HUD** and **Show HUD** buttons affected just the selected quest. The color picker and opacity slider applied and persisted after a full client restart. The preferences audit exercised every theme and the load/save paths for per-quest visibility. |
| Upgrade and regression | Format-1 quest data and progress loaded into the format-2 implementation. Dedicated startup and restart passed, including recipient privacy and existing progress. Storage, compact layout, and keyboard workflow audits passed. |

The test environment used Minecraft **1.21.1**, NeoForge **21.1.250**, and Java **21**. Dedicated tests used simulated connected players. The graphical tests used an isolated integrated server. Live Solmara and multi-machine network testing of this release are pending.

Release JAR SHA-256 `f38140b320b182e5ce8212db6e22549da4fb1c699d939449e13aa7930fafe2fd`.

## 0.1.3-alpha HUD width update

- The graphical Minecraft 1.21.1 / NeoForge 21.1.250 probe exercised the new **Width** slider. The assigned title was truncated at 100% and displayed in full at 180%. At that width, panel height and text scale stayed steady. Assigned titles display without a prefix.
- The widened HUD fit a 155-pixel logical viewport. Both panels remained reachable after Minecraft changed GUI scale, and width and positions were restored after a full client restart.
- The preferences audit covered the older settings format, range limits, malformed values, and saved widths. Isolated dedicated-server checks passed on startup and restart, including quest permissions and persistence. The live Solmara modpack was outside this test run.

Release JAR SHA-256 `2496e32aa3149b25f0bbbc77fa8584567d41bc065506f02735470c5080ee3102`.

## 0.1.2-alpha command update

- On Minecraft 1.21.1 and NeoForge 21.1.250, a graphical client received a nickname suggestion from an isolated integrated server running RpEssentials 5.0.0-beta4. Using that suggestion assigned a quest with a multi-word title and description. The nickname was stored with an RpEssentials color code and appeared as plain text in the suggestion, with the account shown on hover.
- The dedicated fixture covered case-insensitive account lookup, nickname lookup, duplicate nickname rejection, account-name precedence, offline UUID assignment, player and quest ID completion, quote hints, escaped quotes, empty descriptions, permission checks, and server restart.
- The live Solmara server and a TCP connection between separate machines remain unverified. The client test used Minecraft's in-process connection.

Release JAR SHA-256 `c200c5aa2c641c77a8883f30e6bace4f90f8de936fa6e5145302d6c76206aa75`.

## 0.1.1-alpha regression report

The December 5, 2026 audit used Minecraft **1.21.1**, NeoForge **21.1.250**, and Microsoft OpenJDK **21.0.7** on Windows. The production JAR was built and run in isolated instances and worlds. The saved November 25 Solmara baseline was the version reference.

## Bugs fixed

| Area | Finding | Fix and regression check |
|---|---|---|
| World data | A repeated JSON property silently replaced the first value. The original build discarded an earlier quest list and accepted a conflicting format version. | Reject duplicate keys in recognized save records. A corrupted dedicated world reached the ready state, showed the journal error, denied writes, and preserved the original bytes. |
| Save form | While waiting for the server, edits to the visible draft could be lost when the form closed on success. | Freeze the submitted draft and pause navigation from the form until the acknowledgement. A delayed-acknowledgement probe reproduced the old behavior and passed with the fix. |
| Write errors | Leaving the journal for the HUD editor could swallow a mutation failure. | Retain the server's error in the journal state. An actual failed disk replacement kept the quest incomplete, preserved a separate form draft, and allowed it to be saved once after recovery. |
| Keyboard | A completion update dropped checkbox focus. A full snapshot also left the list focused on a row object it had just removed. | Restore focus to the current widget and the matching quest UUID. Both failures reproduced on the original release. Space can complete and reopen the same quest across acknowledgements. |
| Sync recovery | A sync failure offered no retry on the journal. Its message could remain after a successful refresh. | Add **Retry** and clear the sync error on a successful snapshot. The graphical probe recovered using a real server snapshot and kept the existing quest. |
| Short windows | The description could extend beyond its panel into the status area. | Use a compact journal and form layout. At a 320 × 140 logical viewport the description remained visible, and the form retained a multiline draft while resizing. |
| HUD geometry | Rounding each panel's height independently could reduce the intended gap in a very short viewport. Dragging when an axis had no room could also overwrite that axis's saved position. | Reserve rounding space, use a conservative double-precision scale, and preserve the anchor on a blocked axis. The layout matrix passed **29,040** cases. |
| Admin status | An assignment's status command accepted higher page numbers even though it presents a single player. | Reject page 2 and higher for single-player results. Dedicated tests also checked valid last pages and the next page for the admin list. |
| Large saves | Repeated small JSON writes added overhead as a world's quest history grew. | Buffer writes while keeping the existing format, flush, and atomic replacement. Two timed runs per variant showed a lower median and p95 at every sampled size. |

## Coverage

| Area | Verification |
|---|---|
| Storage and rules | **12,812 assertions** in the expanded audit. This covered 28 malformed or incompatible save cases, exact format-1 upgrade, a three-actor permission and visibility matrix, ASCII/accented/CJK/supplementary text limits, 99/100/101 quota edges, a 300-entry journal, atomic write failure, recovery, idempotence, and 3,600 seeded operations with periodic disk reloads. A graphical client also opened a world written by the original released JAR and read its saved title and multiline description. |
| Storage soak | Two 10-minute runs, one before buffering and one on the release JAR, each passed **28,800 operations** and **101,328 assertions** with periodic reloads. The same 120 deterministic seeds were used for both runs. |
| Dedicated runtime | Initial start, restart, and a separate corrupt-save start reached `Done`. Simulated peers exercised permission levels 0/1/2, isolated private deltas, per-player global progress, offline UUID assignment, username change, stale connections, bounded snapshot batches, per-player rate limiting, admin edit and removal. A four-minute dedicated soak completed **1,416 player-rounds** with 12 simulated peers per round, checking completion and reconnect state. The largest observed gap between tick callbacks was 153 ms. JVM class-load logs showed no Questkeeper client classes on the dedicated side. |
| Payload codec | Requests, snapshots, deltas, and replies round-tripped, including maximum-length CJK and supplementary text, snapshots of 0/1/19/20 entries, and all completion states. Validation covered oversized titles and unsupported actions. |
| Graphical workflow | The real NeoForge client used Minecraft's in-process connection. Probes covered the K key and command fallback, blank and multiline input, CRUD, cancel and confirm deletion, focus, retry after a real server cooldown, save failure, dimensions, death and respawn, switching worlds, cache cleanup, and rejoining in the same process. A maximum-size 300-quest journal with maximum-length Unicode text synchronized successfully. All three 100-entry tabs opened, mouse scrolling worked, and attempt 101 showed a useful error while keeping the draft. |
| HUD and preferences | Classic, Parchment, and Midnight rendered in the game and editor. The settings audit checked **48** style/visibility combinations, legacy preferences, malformed values, limits, reset, and write errors. The graphical probe checked overflow, scale, independent dragging, saved positions after restart, and ordinary gameplay mouse capture. |
| Copied client modpack | The isolated `TEST MOD PACK` copy with Creeper Overhaul omitted launched and opened a synchronized journal. The full copy has a known sandbox startup failure during Creeper Overhaul's cosmetics initialization, previously reproduced in a control with Questkeeper absent. |

## Save latency

Each variant ran twice on the same host, with 100 measured completions at each size per run. Timings include JSON serialization, flushing, and atomic replacement. Ranges show the results from the two runs in milliseconds.

| Stored quests | Before p50 | Buffered p50 | Before p95 | Buffered p95 |
|---|---:|---:|---:|---:|
| 48 | 2.77–2.83 | 2.45–2.56 | 3.33–3.48 | 2.71–3.05 |
| 300 | 4.85 | 3.62–3.66 | 6.97–7.81 | 3.98–4.75 |
| 1,200 | 10.35–10.51 | 6.50–6.55 | 12.98–15.48 | 7.21–8.38 |
| 4,800 | 35.01–35.55 | 17.70–17.94 | 40.76–74.52 | 20.80–20.93 |

The largest fixture was roughly 3 MB. Its individual worst cases still exceeded 500 ms in both variants. Saves still rewrite the whole file on the server thread. These are local storage timings and do not establish latency on Solmara's host.

## Remaining verification

- The host denied TCP loopback connections with Windows error 10013. Dedicated tests used simulated peers alongside the real in-process client tests. A normal two-client TCP session remains unverified.
- The live Solmara instance, Linux startup, and low-end Intel Iris 6100 rendering remain unverified. All world changes in this audit were confined to isolated test worlds.
- Offline assignments use the UUID recognized by the server. Manual quest pins remain deferred. The HUD shows the first applicable quests in creation order up to the configured per-section limit.
- Gradle's distribution download is blocked here. The production artifact uses the exact cached Minecraft and NeoForge dependencies. An offline rebuild from the extracted source ZIP matched the release JAR byte for byte.

Release JAR SHA-256 `94265a3a84e2028039ec810891905b865f567e3d3249dd3d98b5cbc57287a5cb`.

## Reproduce the checks

Build the JAR first with Gradle or `tools/build_offline.py`. Use a fresh scratch directory per run. This command runs the standalone model, storage, and HUD preferences checks.

```sh
python checks/run_checks.py --minecraft-install "/path/to/launcher/Install" \
  --java-home "/path/to/jdk-21" --directory "build/audit" \
  --model --storage-audit --hud-preferences
```

| Task | Additional runner flags |
|---|---|
| Timed storage exercise | `--soak-minutes 10` |
| Save benchmark | `--benchmark` |
| Dedicated start and restart | `--server-libraries /path/to/libraries --no-tcp` |
| Dedicated corrupt-save check | `--server-libraries /path/to/libraries --no-tcp --corrupt-server` |
| Dedicated timed peer exercise | `--server-libraries /path/to/libraries --no-tcp --server-soak-seconds 240` |
| Graphical regression | `--client-world-seed /path/to/seed --gui-audit release` |
| Admin panel, formatted descriptions, milestones and scrollbar drag | `--client-world-seed /path/to/seed --gui-audit admin` |
| Real client cooldown and retry | `--client-world-seed /path/to/seed --gui-audit rate-limit` |
| Full journal and quota rejection | `--client-world-seed /path/to/seed --gui-audit capacity` |
| Graphical styles and client restart | `--client-world-seed /path/to/seed` |
| Dimension, death, and world transitions | `--client-world-seed /path/to/seed --gui-audit worlds` |
| Actual write failure and recovery | `--client-world-seed /path/to/seed --gui-audit write-failure` |
| Read a world from that original-release probe | `--client-world-seed /path/to/original-probe/client/saves/questprobe --gui-audit upgrade` |

The graphical runner copies its world seed. The dedicated probe's `--no-tcp` switch applies only to the fixture and can be omitted on a host that allows TCP. The production JAR contains no probe code.
