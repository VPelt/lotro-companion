# Canonical MQTT source adapter (optional staging branch)
 
The existing MQTT synchronization is unchanged until an operator **explicitly**
selects the canonical export profile. Canonical support in this branch does not
commission identities or migrate existing MQTT data. Do not select it in a
running environment until the matching writer datasets, producers, crosswalk,
readiness, observation precision and migration have been accepted. No dual
write is performed. The ordinary local-client import and its scheduling remain the same; write
confirmation is separate from successful local import. When canonical sync is
enabled, the existing manual Import action also forwards its successfully
imported fresh files through precisely the same exporter and approved
world/name crosswalk as the periodic run. No new GUI controls, export XML
changes, duplicate legacy write, or manual upload when sync is disabled.
Unknown names do not fall back to another character or to legacy.

## Configure

The current broker, username/password handling, TLS, interval and extended
snapshot controls remain in the single Companion MQTT settings dialog. It
offers an export profile, `legacy` (the default for old configuration files)
or `canonical`. Saving canonical requires an approved local crosswalk
`~/.lotrocompanion/canonical-mqtt.properties`. This file has **no credentials**
and is not part of the repository. The settings file keeps
`exportProfile=legacy` or `exportProfile=canonical`; if edited externally,
restart Companion to load/validate settings. Do not enable both contracts.

Example only, synthetic identifiers (not valid game IDs or an operational
configuration):

```properties
producer=synthetic-companion
alias.example\ world|testone=character-one
alias.other\ world|testone=character-two
observationPrecision=date
tier.COOK.1=example-cooking-tier
rank.00000010.1=sample-rank|100|200
guild.00000010=sample-guild
wallet.000000FF=currency
```

World and name alias keys are lowercase, separated by a vertical bar; spaces
in Java Properties keys must be escaped. Both parts come from the normal
successful importer, never guessed from a file path or a global current
character. The subject ID is a pre-registered stable opaque ID (or verified
world+game ID) from the writer's registry. Same names on separate worlds are
isolated. Unknown characters do not publish at all, even if the native import
succeeded; no registration message is sent. No game/account ID is fabricated.
The fork's current importer provides character name/world only, not a verified
account ID or stable game character ID. No shared/account observations are
emitted. The account wallet/bank are not copied from character XML.

The canonical writer must configure explicitly allowed producer and reference
types for the character datasets below. The profile's optional mapping
properties come from reviewed shared catalog data, not guesses. Ambiguous
mappings are withheld and reported; unrelated facts in the same or other
group remain eligible.

| Existing fresh file / dataset | Canonical facts |
| --- | --- |
| quests, deeds | Exact ID, explicit state and present completion count (including 0); an underway repeatable can have a prior completion count |
| reputation | Faction ID and rank-local points / requirement plus a rank reference only with confirmed cumulative threshold crosswalk |
| crafting | Explicit shared crafting-tier ID, proficiency and mastery XP; recipes learned; guild rank and points only with confirmed crosswalk |
| virtues | Game ID, explicitly recorded rank and XP; no slot/earning guesses |
| wallet (extended) | Game item ID and explicit quantity, including 0; type must be mapped to the canonical `currency` or `item` |
| skills, emotes (extended) | Positively available ID `unlocked=true` |
| titles, birds (extended) | Positive acquired/known ID `owned=true` |
| travel_destinations (extended) | Known discovered ID `unlocked=true` (stable-master discovery, not a travel-skill grant) |

Core source at 24.12 confirms crafting XML profession keys are
`Profession.getKey()` and `level tier` is an ordinal; use
`tier.<profession key>.<ordinal>=<shared craftingTier ID>` only with a
confirmed crosswalk. The singular B3 crafting-tier `completed` has not been
mapped to either separate mastery/proficiency completion flag. The core
`FactionStatus.getReputation()` is cumulative (and may be absent). The XML
tier number is a local faction rank ordinal, not a global ID.
`rank.<faction hex ID>.<ordinal>=<shared rank ID>|<lower cumulative threshold>|<upper cumulative threshold>`
is required to derive rank-local points = cumulative minus lower and target =
upper minus lower. A cumulative value outside the proven interval is withheld
rather than clamped. A verified final rank can use equal bounds only where the
source truly caps cumulative points there. Guilds use
`guild.<faction hex ID>=<shared guild ID>`; same rank mapping rules apply.
The Log Book catalog did not expose actual rank/tier IDs or threshold data
in the checked example; no real mapping is seeded here. Wallet ID/type mapping
is explicit because both item-like and currency-like entries may appear in the
core wallet XML. Unmapped XML entries are never fabricated, and missing entries
never erase existing state. Core writer evidence: public tag
[lotro-core 24.12](https://github.com/LotroCompanion/lotro-core/tree/24.12).

Source fields here are named stable functional facts. Observation messages use
MQTT 3.1.1 and QoS 1, **non-retained**:
`lotro/observations/<producer>/progress/<subject>/<dataset>`.
No direct canonical state, index, manifest, device or discovery publications.
Reference fields use typed identifiers; all envelopes and fact coverage
remain partial until the source can attest full completeness. No unknown
is represented as zero or false. A fresh empty list cannot clear any
previous fact. Existing affirmative false for skill/emote availability is not
treated as lost ownership because that semantics was not established.

The exporter checks the existing successful-import status and fresh group file
write, bounds bytes, reads XML securely, verifies file modification time was
unchanged during read, and records the source XML SHA-256. It limits each
message to 110 KiB (below the staged writer default 128 KiB) and batches by
reference, preserving rank aggregate atomicity; oversized groups fail closed.
Use negotiated lower broker limits before deployment. An exact unchanged batch
is retried with identical ID/body. IDs are a hash of the full message before ID
insertion; regenerated messages may get distinct IDs but same evidence never
changes the previously merged fact. Application ACK arrives on
`lotro/acks/<messageId>`; only accepted/unchanged dispositions count as
confirmed observations. Unchanged does **not** mean every fact was applied.
Conflict/rejected/expired group messages are reported without marking success;
not-ready or no ACK stops the bounded attempt. No queue survives a failure.
Stopping/changing settings before an observation suppresses further publications.

## Observation precision

A fresh file's modification instant is **not** an exact game-field observation
time. Default schema revision 1 uses `observedAt:null` and the observed local
date (only if the successful live import's start/write interval is on one
date), with actual interval bounds and source content hash in evidence.
It never uses file modification/import/publication time as an invented exact
observation instant. Date-only cannot safely replace a conflicting precise
manual fact using the original B3 reducer. This is intentionally conservative.

The separately staged writer precision extension supports schema revision 3:
paired `observationNotBefore` / `observationNotAfter` and optional attested
date plus `observationTimeZone`. After upgrading the writer and **independently
verifying each actual native extraction path** (that its facts are live,
not old merged XML rewritten now), enable precise interval support for only
those groups with

```properties
observationPrecision=interval
intervalEvidenceGroups=virtues
```

This example group is synthetic test coverage, not an actual Windows capture
attestation. Other groups continue with date-only. Neither instant is claimed
to be the exact observation time: the lower bound is run start, the upper
bound is the fresh local write. An interval overlapping a manual change must
not supersede it. A proven later non-overlapping interval can. If the native
extractor exposes exact per-record timestamps in a future implementation,
those may be recorded only with evidence of their semantics. The full actual
native evidence and V3 writer deployment are production gates, not assumed
from synthetic tests.

## Tests

`CanonicalObservationSelfTest` requires Java and the same Paho 1.2.5 JAR as
normal Companion MQTT. Compile the six standalone MQTT Java classes
(`CompanionSnapshot, CanonicalProfile, CanonicalObservation, MqttSettings,
MqttTransport, MqttSessionCredentials`) and the test. The test checks two
same-named characters on different worlds, stable scope, all eleven groups,
repeat and zero, withheld mapping, no empty erasure, strict ACK, partial
evidence, bounded batches and the opt-in v3 interval shape. Existing legacy
converter, extended converter, settings and periodic target tests remain.

Optional `tools/test-canonical-mqtt.py --writer <reviewed-writer-package-directory>
--java-classpath <compiled-classes:paho-jar> [--interval]` runs the Java
source transport against a real, disposable loopback aMQTT 0.11.3 broker and
the separately supplied standalone writer. Needs Python aMQTT + Paho MQTT
2.1 and that writer's dependencies. `--interval` additionally validates/sends
the v3 fixture; do not use with a writer that lacks the precision extension.
The test initializes **only** the randomly assigned loopback broker using
synthetic subjects and retains no external data.

Full native Windows import, live game character/world registration crosswalk,
actual extractor precision/field completeness, authoritative rank/tier/wallet
mappings, live broker performance/limits and controlled migration to the
canonical contract remain unverified; do not switch production based on this
synthetic test.
