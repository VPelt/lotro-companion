# Home Assistant MQTT synchronization (v1)

One optional function: periodically run Companion's existing local-client importer
and forward the freshly imported character snapshots to Home Assistant over MQTT.
No game-memory extraction method is added. Normal manual imports remain available
independently, and MQTT failures do not undo a successful local import.

## Build locally

Run the complete fork from a local checkout using the instructions in
[development.md](development.md). The source launcher compiles every
application Java file against the library versions from the installed
Companion distribution and runs the compiled main class. No Actions
workflow is required. The optional normal Maven build retains the upstream
parent and dependencies, with Eclipse Paho MQTT v3 client 1.2.5 added.

To exercise the standalone converter, compile the two Java files
`CompanionSnapshot.java` and `CompanionSnapshotSelfTest.java` into a temporary
class directory and run `delta.games.lotro.integration.mqtt.CompanionSnapshotSelfTest`.
Optionally pass three arguments: a local directory containing your five
private XML files, a local output directory, and your character name. The
test writes JSON only to that output directory. Do not commit the files.

## Configure from the application

Open **MQTT settings…** on the main window (directly below the existing
toolbar), from the local-client import window, or from **File → Home Assistant…**.
All entry points open the same settings. Configure the broker, username/password,
interval (5, 10, 15, 30 or 60 minutes), optional extra snapshot groups, and
**Enable periodic import and MQTT forwarding**. The first run starts immediately
when enabled; subsequent runs wait the selected interval after completion.
The main-window **Start sync / Stop sync** button changes the same saved enabled
setting; the status shows a running import/forward, last result, waiting state or
next countdown. No import window needs to stay open.

There is no fixed character/world setting: every cycle discovers the running LOTRO
client, imports its actual character with the ordinary importer and uses the
completed import's character/world to locate the local XML. If several clients
are running, Companion waits rather than selecting one arbitrarily. No manual
import or successful prior export is required to start. Manual imports use the
same underlying worker lock but do not trigger this separate scheduled workflow.

**Test connection** establishes a short-lived MQTT connection using the entered
fields. It runs on a background worker; no topics are published or changed.
A successful test verifies broker authentication, not publish permission.
The last-export status records how many selected snapshots were published or
skipped; details remain available in the settings window.

For an authenticated broker, type a password and save it for this application
session, or supply `LOTRO_MQTT_PASSWORD` in the process environment.
Passwords are not persisted by the integration itself. For the VS Code source launcher, an optional Git-ignored `.env.local` file can supply the environment variable across restarts; it stores the password as plain text. See [development.md](development.md). A remembered password is
scoped to the broker and username; selecting a different connection does not
reuse it. Forget password clears the session value, not any externally supplied
environment variable. For unattended restart with an authenticated broker,
make the environment variable available to Companion at launch. Otherwise
periodic local import still resumes, but forwarding fails until the password
is supplied. TLS validates the broker's certificate and host name.
Unencrypted TCP is intended only for a trusted local network.

The same settings can be managed at
`%USERPROFILE%\.lotrocompanion\mqtt.properties` on Windows
(`~/.lotrocompanion/mqtt.properties` elsewhere; restart Companion after external edits):

    periodicEnabled=true
    intervalMinutes=10
    broker=ssl://YOUR_BROKER:8883
    username=YOUR_MQTT_USERNAME
    extended=false

Omit username for anonymous access. Missing settings default to stopped.
Both enabled and stopped states persist across application restart. Legacy
`enabled`, `character` and `world` properties are no longer used: broker and
scope are preserved, but the old manual-export authorization does not silently
enable background synchronization of any character. Click **Start sync** once
after upgrading.

The existing topic contract is character-name based, not world based. Do not
use identical character names on multiple worlds with this v1 contract; they
would share the same MQTT topic. No HA topic or discovery schema is changed.

After the periodic import completes, groups whose XML files were freshly written
during that import are published to:

| Topic suffix under lotro/character_<lowercase-character>/companion/ | Data |
| --- | --- |
| quests | Completed IDs, underway quests, completion counts and Book 2/3 |
| deeds | Completed and underway IDs, completion counts when present |
| reputation | Known faction tiers and totals; separate unknown IDs |
| crafting | Professions, tiers, XP, mastery, learned recipe IDs and guilds |
| virtues | Virtue ranks and XP, not active slots |

Each topic uses QoS 1, retained JSON, matching the existing Home Assistant
v1 contract. The original five topics and payloads are unchanged. The integration
does not publish discovery messages; use the existing HA MQTT sensors and
their existing topic definitions.

## Extended character data (opt-in)

In **File → Home Assistant…**, select **Include extra character data** to
enable six additional topic suffixes below the same character prefix.
This is equivalent to `extended=true` in mqtt.properties. The default,
including for existing settings files, is false. The periodic importer uses the standard Companion default selection (all extractable groups except archive gear); the MQTT option only controls which supported fresh files are forwarded. No extraction capabilities are added.

| Topic suffix | Local character file | Snapshot data |
| --- | --- | --- |
| wallet | wallet.xml | Character-bound currency/item entries with quantity |
| skills | skills.xml | Available skills (including collection-related skills when present) |
| titles | titles.xml | Acquired titles |
| emotes | emotes.xml | Available emotes |
| travel_destinations | discoveredDestinations.xml | Discovered travel destinations |
| birds | birds.xml | Known birds |

All snapshots have the same common v1 fields as the original topics, including
source, character, snapshot_date, sha256, schema_version and count. The additional
fields are:

- Wallet: `scope: "character"`, `items: [{id, name, quantity}]`,
  `source_timestamp_raw` (the optional original XML status time, no unit conversion),
  and `unlisted_amounts_known: false`. IDs are eight-character uppercase hex or
  null for an entry without a game ID; names may be null. Quantity zero is
  preserved. Count is the number of entries, not a sum of unrelated currencies.
- Skills, emotes and birds: `known_ids`; titles: `acquired_ids`;
  travel destinations: `discovered_ids`. These lists contain sorted uppercase
  hex IDs. Skills/emotes require explicit `available="true"`, as written by
  Companion. The other three writers only emit acquired/discovered/known records.
  Every list has `total_records` and `unlisted_status_known: false`: an ID not
  present is not evidence that the game reward is not owned.
- When names exist in the source XML, an optional `names` object maps IDs
  to names. `names_included: true` means this object is included in full (it may
  be empty); false means it was omitted wholesale to keep the complete ID list
  within the existing 16 KiB limit. No identifier or wallet entry is silently
  truncated; an oversized required payload is skipped.

These groups are separate from Home Assistant's existing five MQTT sensors,
and will require new sensor definitions in a later integration step.
The character wallet is **not** the account/server shared wallet or an account-wide
LOTRO Points balance. Account directories, bags, equipped items, inventory and
manual helper values remain untouched. Unlocked skills do not prove equipment
ownership; mounts, instruments, travel skills and cosmetic collections can be
resolved against their actual skill IDs in a later catalog integration, not
inferred from English names. Stable-master discovery is not a travel-skill unlock.
No asset files or local icon paths are published.

The extra topics follow the same freshness, QoS and retained-state rules.
Disabling the extra export stops future publications; previously retained values
are not deleted automatically. Missing or invalid input leaves previous state
intact. Verify the source date/health before claiming a current zero or unknown
reward. No action workflow is needed.

Freshness is based on the file modification time and normal import FINISHED
status. Unchanged, missing, oversized or malformed files are skipped instead
of replacing a prior retained snapshot. A snapshot is capped at 16 KiB
to avoid large HA attributes; more extensive characters may need a future
versioned/partitioned contract. Unknown reputation is not zero. The
network export occurs on the existing import worker, not Swing's UI
thread. Broker failures are logged without passwords or payloads. A
publish can fail halfway through a group of snapshots; each retained
topic is independently valid, and the next successful import can refresh it.

## Periodic behavior and live acceptance check

- The application-wide timer is independent of the import window. Closing the
  window or opening settings does not stop it. Changes are applied only on Save.
- Each cycle runs process discovery, local import and MQTT forwarding on one
  background worker; simultaneous manual and automatic imports are forbidden.
  An automatic cycle waits for any ongoing manual import.
- No client, multiple clients, inaccessible client, missing completed identity,
  import errors and MQTT failures all leave synchronization enabled and retry
  at the next interval. No old snapshots are published if import failed.
- Stop is persistent, prevents new runs, and lets an already-running local
  import finish. Stopping or saving changed settings before forwarding checks
  suppresses publication from that job; a network send already in progress may
  finish. Closing Companion stops its timer without altering its saved state.
- MQTT forwarding preserves previous retained data for unavailable/skipped
  groups. The next cycle attempts forwarding freshly imported files again;
  no independent periodic MQTT-only task or continuous broker connection exists.

On Windows using the real Companion distribution:

1. Configure the broker, enable sync, and choose a 5-minute interval. Verify
   the main window changes from importing to publishing to the next countdown.
   Close the import dialog and wait for a second cycle.
2. Check Home Assistant's existing five MQTT sensors (and six extended topics
   if enabled) against the current character's snapshots. Switch from one
   character to another in the same game client; confirm the new topic prefix.
3. Log out or close LOTRO; verify the waiting/retry state and no stale upload.
   Launch LOTRO again and log in; verify recovery without manual re-arming.
   Open multiple clients; verify that no client is chosen automatically.
4. Trigger a manual import while the timer is due; verify mutual exclusion.
5. Turn off the broker; verify local import completes and the main status
   indicates failed forwarding. Restore broker and verify the next cycle.
6. Stop synchronization and restart Companion; verify it is still stopped.
   Start synchronization, exit Companion, relaunch and verify it resumes.

## Tests

`MqttSettingsSelfTest` verifies legacy migration, enabled/stopped persistence,
interval validation, dynamic topic roots, and session-only credential behavior.
`PeriodicImportScheduleSelfTest` verifies immediate first run, serialized
cycles, completion-relative interval, retry after failures, settings changes
and persistent-stop scheduler semantics; it checks ambiguous process selection.
`PeriodicTargetSelfTest` verifies dynamic identity/topic naming and suppresses
forwarding when settings change or synchronization is stopped.
The complete Companion build and native Windows client/MQTT acceptance checks
require the official local runtime and a real broker.

## Extended snapshot tests

`ExtendedSnapshotSelfTest` uses small synthetic XML fixtures based on
lotro-core's actual XML writers (WalletXMLWriter, SkillsStatusXMLWriter,
TitlesStatusXMLWriter, EmotesStatusXMLWriter, DiscoveredDestinationsXMLWriter,
BirdsStatusXMLWriter). It checks opt-in data conversion, exact IDs, explicit
availability, zero quantities, duplicate/invalid records, secure XML parsing,
and the complete-ID-list payload size policy. The settings and periodic target self-tests cover opt-in persistence, legacy migration and rejection of a changed scope. Real import/export data and the six new retained topics
still need acceptance testing with the Windows client and MQTT broker.


## Canonical MQTT profile (staged, not enabled by default)

See [canonical source adapter](home-assistant-canonical-mqtt.md) for the opt-in producer-only observation contract, approved identity crosswalk, precision and test instructions. The legacy profile remains the default.
