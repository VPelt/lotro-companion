# Home Assistant MQTT export (v1)

Optional one-way export for the Companion's existing local-client import.
No game-memory handling is added or changed. The import remains usable
without MQTT, and broker failures do not cause the normal import to fail.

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

Open **File → Home Assistant…**, or click **Home Assistant…** in the local-client
import window. Select an existing imported character (its exact name and world
are filled in), or enter them manually. Enter a broker URI and username, and
enable automatic export when ready.

**Test connection** establishes a short-lived MQTT connection using the entered
fields. It runs on a background worker; no topics are published or changed.
A successful test verifies broker authentication, not publish permission.
The separate export status records the last attempt in the running process,
including how many of the five snapshots were actually published or skipped.
The import window shows a compact summary and a detailed tooltip.

For an authenticated broker, type a password in the dialog and save it for this
application session, or supply `LOTRO_MQTT_PASSWORD` in the process environment.
Passwords are never persisted by the integration. A remembered password is
scoped to the broker and username; selecting a different connection does not
reuse it. Forget password clears the session value, not any externally supplied
environment variable. On restart, re-enter the session password or use the
environment variable. TLS validates the broker's certificate and host name.
Unencrypted TCP is intended only for a trusted local network.

The same settings can still be managed manually at
`%USERPROFILE%\.lotrocompanion\mqtt.properties` on Windows
(`~/.lotrocompanion/mqtt.properties` elsewhere):

    enabled=true
    broker=ssl://YOUR_BROKER:8883
    username=YOUR_MQTT_USERNAME
    character=YOUR_CHARACTER
    world=YOUR_EXACT_WORLD_NAME

Omit username for a broker explicitly configured for anonymous access.
With no file or with `enabled=false`, nothing is exported. Only the matching
character and world are exported. The character is used in the existing
topic name, so configure only one world/character per topic.

After selecting and importing the character in Companion, groups whose
XML files were freshly written during that import are published to:

| Topic suffix under lotro/character_<lowercase-character>/companion/ | Data |
| --- | --- |
| quests | Completed IDs, underway quests, completion counts and Book 2/3 |
| deeds | Completed and underway IDs, completion counts when present |
| reputation | Known faction tiers and totals; separate unknown IDs |
| crafting | Professions, tiers, XP, mastery, learned recipe IDs and guilds |
| virtues | Virtue ranks and XP, not active slots |

Each topic uses QoS 1, retained JSON, matching the existing Home Assistant
v1 contract. Only the known five character files are read; account,
inventory, wallet and manual helper values are untouched. The integration
does not publish discovery messages; use the existing HA MQTT sensors
and their existing topic definitions.

Freshness is based on the file modification time and normal import FINISHED
status. Unchanged, missing, oversized or malformed files are skipped instead
of replacing a prior retained snapshot. A snapshot is capped at 16 KiB
to avoid large HA attributes; more extensive characters may need a future
versioned/partitioned contract. Unknown reputation is not zero. The
network export occurs on the existing import worker, not Swing's UI
thread. Broker failures are logged without passwords or payloads. A
publish can fail halfway through a group of snapshots; each retained
topic is independently valid, and the next successful import can refresh it.

## First live acceptance check

1. Open Home Assistant settings. Configure the broker, character and world,
   enter the password or use the environment, test the connection and save.
2. Run the normal local-client import. Check the export status in the dialog or log.
3. Check all five existing HA sensors for the new snapshot date/checksum.
4. Verify a newly completed quest or a changed reputation value.
5. Turn off the broker, confirm that the normal import still completes.
6. Disable automatic export in the settings window.

## Optional periodic synchronization

After the first successful manual import **and** MQTT publication, the import
window offers a session-local automatic import control:

- Select 5, 10, 15, 30 or 60 minutes (default 10) and click **Start automatic**.
- The timer repeats the selected import scope, using the existing Companion
  process discovery and importer. Select the import groups you want before
  starting; the process and scope controls are locked while automatic mode runs.
- The next interval starts when extraction and MQTT publication have completed,
  not when the previous run started. A monotonic countdown is displayed.
  Imports cannot overlap, even if a dialog is closed and reopened.
- **Stop automatic** prevents future runs; an already-running import can
  finish. Closing/hiding the import window or opening its MQTT settings also
  stops automatic mode. It is not automatically re-enabled on application startup.
- Before a repeat import, the existing process discovery must find exactly one
  process matching the manually verified selection and its display label.
  If that verification fails, the mode pauses rather than choosing another process.
- The imported character/world and enabled MQTT broker/user are checked against
  the manually verified target before publication. A changed identity receives
  no MQTT publication (the regular Companion importer may already have updated
  its local character data). Import failure, MQTT failure, missing credentials or
  a changed target pauses automatic mode; verify again with a manual import.
- If no freshly written XML snapshots are available, the previous retained
  state is preserved. No MQTT connection is needed for an unchanged snapshot;
  connectivity is checked on the next actual publication.

The actual process identity comparison depends on the installed Companion
memory-library implementation of process equality/display. The scheduler fails
closed if it cannot verify that identity; verify against the real Windows
client before relying on repeat imports. A live test should exercise two
automatic cycles, Stop, changing/restarting the game client, and a broker
failure on a changed snapshot.

No new HA entities or continuous broker connection are created. The timer and
last-export status are session-local. No new game-memory extraction method
has been added.

## Settings tests

Compile and run `MqttSettingsSelfTest` alongside `MqttSettings` and
`MqttSessionCredentials` using a local JDK. It exercises disabled defaults,
atomic settings round-trip, input validation, the unchanged topic prefix,
credential scoping and non-persistence without a broker.
The Swing panel has been checked in a headless Java layout preview with
synthetic character data; the real Windows look-and-feel, complete Companion
build, authentication and publish permissions still require local verification.

The scheduler and target-pinning self-tests are
`PeriodicImportScheduleSelfTest` and `PeriodicTargetSelfTest`. They cover explicit
arming, non-overlap, delay after completion, stop after current run, pausing
on failure, and refusing a changed target before publication. The changed
Java sources were checked with Java 8 source/target settings against local API
test doubles, and the control panel was rendered headlessly. The complete
Companion dependency build and actual LOTRO/MQTT cycles are still unverified.
