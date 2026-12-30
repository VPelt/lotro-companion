# D3a — Companion quest/deed objective source evidence (#2)

Staged on B2 `04175b62613ae19f19f82e6ed93c2f0e6b725f73`. No Windows installation, game/client extraction, HA/MQTT publication or profile switch; no actions/build. Existing default legacy and canonical outputs unchanged unless an operator explicitly enables the new **source-evidence** field after D3b support. The local canonical adapter remains the only write path.

## Actual source evidence and limitations

Confirmed the actual public [lotro-core 24.12 XML writer](https://github.com/LotroCompanion/lotro-core/blob/24.12/src/main/java/delta/games/lotro/character/status/achievables/io/xml/AchievablesStatusXMLWriter.java) and [parser](https://github.com/LotroCompanion/lotro-core/blob/24.12/src/main/java/delta/games/lotro/character/status/achievables/io/xml/AchievablesStatusXMLParser.java), pinned public core release used by this fork. Exact parent quest/deed IDs are available. For parent `UNDERWAY` only the writer emits nested `objectiveStatus index,state` and `conditionStatus index,state,count,keys`. Index starts at 0 and is local to the defining quest/deed or objective (the parser resolves via getObjectiveStatus(index) and getConditionStatus(index)). NOT a stable globally shared objective ID; cannot join Log Book step number by ordinal or name. Writer does not serialize nested status for completed parents. `UNDEFINED` not serialized as state, missing state means unknown here, not asserted not-started. Empty/malformed/duplicate objective evidence must not imply completion or erase prior data.

Critical: [ObjectiveConditionStatus.updateInternalState()](https://github.com/LotroCompanion/lotro-core/blob/24.12/src/main/java/delta/games/lotro/character/status/achievables/ObjectiveConditionStatus.java) initializes null count to 0 and writes required target count if state=COMPLETED; [AchievableObjectiveStatus.updateInternalState()](https://github.com/LotroCompanion/lotro-core/blob/24.12/src/main/java/delta/games/lotro/character/status/achievables/AchievableObjectiveStatus.java) propagates parent objective completion into condition state. Therefore **even explicit XML count=0 or completed count is not actual native observation proof**. A positive noncompleted serialized count is an exact source value but still may be merged/history/manual data. Keys are not exported or counted: their exact semantics have not been independently proven. CompletionCount of the parent is separately preserved by B2, not a unique attempt identifier or objective counter.

The actual fork's `ClientImportRunner` calls the external `delta-lotro-memory:6.9` MainExtractor dependency (see pom.xml); no accessible corresponding pinned native extractor source was established in this pass. Runtime import FINISHED + fresh XML file-write proves a serialization interval, not exact objective extraction time or completeness. No native capture hook falsely claimed. No real personal samples in this public branch.

## Additive producer contract

Keep opt-in OFF until D3b writer actually supports `objectiveSourceEvidence`:
```properties
# only post acceptance, not current production config
objectiveEvidenceGroups=quests,deeds
```
Only quests/deeds group names accepted. Default no extension; no new publication on legacy profile. Core parse is used only on canonical path; exact known parent status and completionCount unchanged. Extension reuses ordinary B2 scoped producer and existing partial coverage/source-content hash/ACK, observedAt null and date by default; schema3 attested bounds from the existing group precision contract only if separately verified. No fake per-objective timestamp. One aggregate per exact parent character+quest/deed reference, no new objective reference or registration. Field is known **serialized source evidence**, not known game counter; explicitly unknown counters remain null even when raw serialized count is present. For example synthetic:
```json
{
 "sourceFormat":"companion-core-24.12-status-xml",
 "identityKind":"parent_local_zero_based_indices",
 "coverage":"partial",
 "attemptIdentityStatus":"unknown",
 "serializedCompletionCount":2,
 "objectives":[{
   "objectiveIndex":0,"sourceState":"UNDERWAY","coverage":"partial",
   "conditions":[
     {"conditionIndex":0,"sourceState":"UNDERWAY","countStatus":"unknown","count":null,"serializedCount":17,"serializedCountStatus":"present_unverified"},
     {"conditionIndex":2,"sourceState":null,"countStatus":"unknown","count":null,"serializedCount":0,"serializedCountStatus":"present_unverified"},
     {"conditionIndex":4,"sourceState":null,"countStatus":"unknown","count":null,"serializedCount":null,"serializedCountStatus":"absent"}
   ]
 }]
}
```
An explicitly serialized 0 is retained as RAW evidence only; a missing count or malformed negative/out-of-range value is null with absent/invalid. No active parent objective collection emitted for completed parent, no inferred future steps; no fake IDs. Duplicate/missing indexes or excessive row count withhold nested field, parent observations unaffected. No partial source erasure instruction; absent field must not clear current state. Input XML limits and B2 aggregate message bound remain. Never enable unsupported field against older writer: generic registry would reject the aggregate. No state publication directly.

## D3b handoff and concrete next native gate

D3b can implement and test the source-evidence field independently of actual production data: strict bounded nested schema and provenance, under same parent scoped facts; render raw source in diagnostics separately from canonical actual count; objective arrays are one partial source snapshot, **not** replacement of prior known live progress or authoritative mastery/completion. Require verified mapping from exact source model revision + parent type/ID + objective/condition index to stable shared objective ID, never ordinal/name/equality alone. Verify current parent/attempt; parent completion/unknown/repeat reopened or no proven attempt identity cannot imply prior attempt counts current. Preserve old recorded facts as historical, not display fresh current if absence/attempt changed; don't let partial raw evidence overwrite any real live count. Separate operational per-objective typed facts (writer keyed by parent+stable-objective/condition+attempt or explicit local-source locus only if that identity is reviewed) only when actual capture gives counter, provenance and verified mapping. Unknown count stays null; no completion trigger from this sourceEvidence object. Need a defined source model/catalog revision tie for index crosswalk, and writer read-side must recognize mismatched model/mapping.

Minimum native proof for actual counters: capture only the specific quest/deed+condition before core updateInternalState/merged or persisted XML normalization, with actual source field-presence and value and extraction interval (or exact proven timestamp) plus current attempt/source identity. Compare at least one positively known native counter (including genuine zero if available), one unavailable/undefined condition and one repeat attempt; ensure missing count never converted to zero and completed derived target cannot masquerade as actual counter. The public source confirms how to intercept semantically, but actual native dependency path is not yet verified. No guessed game values. Only after D3b writer contract, source proof and approved identity/crosswalk can operational verified numeric exports be enabled. Future quest chain/requirements remain shared master source C1.

## Test evidence

Standalone local Java21/ECJ compile of five actual independent classes plus new parser/helper test; `ObjectiveSourceEvidenceSelfTest` exit0. Source-shaped synthetic fixture includes 17 serialized count, 0 serialized, target-shaped complete 10, absent/negative, missing objective, repeat completionCount=2, duplicate index, separate char same display name other world, deed scope, unchanged legacy, default off and interval precision. No game/user data; no full Maven build/Actions, install or broker writes. Keep issue open for D3b and actual native observed counter proof.

### Page budget safeguard

D3b coordination: the actual writer default page limit is 16 KiB, smaller than the B2 observation transport limit. The opt-in source field is withheld (only this field; parent state/completionCount still emitted) if serialized fact bytes plus a conservative 1024-byte framing reserve exceed objectiveEvidencePageBytes (default 16384, optionally lower 2048–16384). No global page limit increase or truncation. Actual writer must still validate exact encoded page size at commissioning. New focused fixture verifies oversized field and lower configured budget, preserving parent facts; standalone Java21/ECJ self-test passed again.
