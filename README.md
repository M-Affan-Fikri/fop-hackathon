# SlotSync UM — Pure Java Backend (Course Rules Compliant)

Automated group schedule and campus study-room optimizer for Universiti Malaya (UM) students.
**Rewritten to satisfy the mandatory coding restrictions:**

| Rule | How it is satisfied |
|---|---|
| **No Java Collections** | No `java.util.*` collection classes anywhere. `java.util.Base64`/regex string helpers are not used for storing objects. |
| **Plain arrays only** | Every store (`StudyGroup` members/slots/meetings, `Database` groups, `CampusVenueCatalog`, JSON parser nodes, multipart fields) is a plain array (`GroupMember[]`, `BusySlot[]`, …) with a separate `int` counter, doubling in size when full. |
| **Inheritance & polymorphism** | `CampusVenue` (abstract) ← `DiscussionRoom`, `StudyLounge`, `ComputerLab`, `CafeteriaVenue`, `QuietStudyArea`; each subclass overrides `describeSpace()` and `groupSuitabilityPenalty()`, used polymorphically by the optimizer. |
| **Custom exceptions** | `SlotsyncException` base with `BadRequestException` (400), `NotFoundException` (404), `BusinessRuleException` (422), `AiServiceException` (502), `StorageException` (500) — thrown and caught across layers. |
| **File I/O** | All data persists to `slotsync-db.txt` (pipe-delimited text records: GROUP/MEMBER/SLOT/MEETING), reloaded on startup, written atomically on every mutation. |
| **Clear design** | Users = UM student study groups; API "screens" = groups → timetable upload → heatmap → recommendations → meetings → agenda → calendar export. |
| **AI feature** | ILMU Console API (OpenAI-compatible) — multimodal vision extraction of MAYA timetable screenshots + JSON-mode agenda/action-item generation, with retry/backoff. |

**No frameworks, no Maven.** Pure JDK 21: HTTP via built-in `com.sun.net.httpserver`, JSON via a hand-rolled parser/writer (`JsonUtil`), multipart parsing by hand (`Multipart`).

## Build & Run

```bash
cd src/main/java
javac -d out slotsync/*.java
java -cp out slotsync.SlotSyncApp --port 8080 --db slotsync-db.txt
```

Set the AI key for Features A and C:

```bash
set ILMU_API_KEY=sk-...        # Windows
export ILMU_API_KEY=sk-...     # macOS/Linux
```

Without a key the server still runs; AI endpoints return `502 AI_SERVICE_UNAVAILABLE`.

## API surface (any frontend can connect)

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/health` | liveness probe |
| POST | `/api/v1/groups` | create study group |
| GET | `/api/v1/groups` | list groups |
| GET | `/api/v1/groups/{groupId}` | group detail |
| POST | `/api/v1/groups/{groupId}/timetables/parse` | multipart: `image`, `memberId`, `memberName` → AI-parsed busy blocks (201) |
| GET | `/api/v1/groups/{groupId}/heatmap` | weekly heatmap 08:00–22:00, conflict counts + free/busy lists |
| GET | `/api/v1/groups/{groupId}/recommendations` | `?durationMinutes=60&preferredDays=SATURDAY,SUNDAY&minAttendancePercent=75` |
| POST | `/api/v1/meetings` | `{groupId, dayOfWeek, startTime, durationMinutes, venueName?, venueLocation?}` → 201 + `calendarUrl` |
| POST | `/api/v1/meetings/{meetingId}/agenda` | `{projectTitle, moduleCode?, briefNotes?, pastMeetingSummary?}` → ILMU agenda + action items |
| GET | `/api/v1/meetings/{meetingId}/calendar.ics` | RFC 5545 iCalendar download |

Full request/response examples: `docs/SAMPLE_PAYLOADS.md` (JSON shapes are unchanged from the previous Spring version, so an existing frontend plan still applies — one field rename: venue objects now include `spaceDescription` instead of `venueType`).

## Package layout (`src/main/java/slotsync/`)

- `SlotSyncApp` — entry point, wiring, CLI args
- `ApiServer` — routing + request handling (HTTP layer)
- `JsonUtil` — hand-rolled JSON parser (parallel-array nodes) and writer
- `Multipart` — multipart/form-data parser (plain arrays)
- `Database` — text-file persistence (load/save)
- `StudyGroup`, `GroupMember`, `BusySlot`, `MeetingSession` — domain models with array+counter stores
- `CampusVenue` + 5 subclasses — inheritance hierarchy for UM venues; `CampusVenueCatalog` seeds 24 venues
- `IlmuClient` — AI feature (vision extraction + agenda generation, retry/backoff)
- `ScheduleOptimizer` — heatmap aggregation, free-window scan, proximity scoring (insertion sorts on plain arrays)
- `CalendarExporter` — `.ics` generation
- `SlotsyncException` — custom exception hierarchy

## Error responses

```json
{ "error": "NOT_FOUND", "message": "Study group not found: grp-x" }
{ "error": "BUSINESS_RULE_VIOLATED", "message": "durationMinutes must be between 30 and 120" }
{ "error": "AI_SERVICE_UNAVAILABLE", "message": "ILMU API agenda generation failed after 3 attempts" }
```
