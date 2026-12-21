# Home Assistant MQTT export (v1)

Optional one-way export for the Companion's existing local-client import.
No game-memory handling is added or changed. The import remains usable
without MQTT, and broker failures do not cause the normal import to fail.

## Build locally

The extension uses the normal Companion Maven project, with Eclipse Paho
MQTT v3 client 1.2.5 added as a dependency. Build from the repository root:

    mvn -DskipTests package

The upstream parent and Delta artifacts must be resolvable in your Maven
environment. Packaging the complete Windows distribution follows the
upstream distribution procedure; the project JAR alone is not a standalone
installer. No GitHub Actions workflow is required or included.

To exercise the standalone converter, compile the two Java files
`CompanionSnapshot.java` and `CompanionSnapshotSelfTest.java` into a temporary
class directory and run `delta.games.lotro.integration.mqtt.CompanionSnapshotSelfTest`.
Optionally pass three arguments: a local directory containing your five
private XML files, a local output directory, and your character name. The
test writes JSON only to that output directory. Do not commit the files.

## Enable

Create `%USERPROFILE%\.lotrocompanion\mqtt.properties` on Windows
(`~/.lotrocompanion/mqtt.properties` elsewhere):

    enabled=true
    broker=ssl://YOUR_BROKER:8883
    username=YOUR_MQTT_USERNAME
    character=YOUR_CHARACTER
    world=YOUR_EXACT_WORLD_NAME

For an existing trusted local-network broker without TLS, specify
`tcp://YOUR_LOCAL_BROKER:1883` instead, recognizing that credentials and
payloads are unencrypted. TLS uses the normal Java certificate validation.
If the broker requires authentication, provide the password via the
`LOTRO_MQTT_PASSWORD` environment variable of the process that launches
Companion. Never put passwords in the repository or command history.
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

1. Configure the broker, character and world. Restart Companion with the
   environment variable available.
2. Run the normal local-client import. Check the log for the MQTT result.
3. Check all five existing HA sensors for the new snapshot date/checksum.
4. Verify a newly completed quest or a changed reputation value.
5. Turn off the broker, confirm that the normal import still completes.
6. Disable the extension by setting enabled=false.

No new HA entities and no automatic listener or periodic game polling are
included in this first version. Add GUI settings/status and automatic
refresh only after the manual import-to-MQTT path works.
