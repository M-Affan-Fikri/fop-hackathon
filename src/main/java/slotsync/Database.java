package slotsync;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * FILE I/O persistence (mandatory rule): the entire database is saved to a
 * single pipe-delimited text file and reloaded on startup.
 *
 * Record formats (one per line, fields escaped by replacing '|' and newline):
 *   GROUP|id|name|moduleCode
 *   MEMBER|groupId|internalId|studentId|memberName|imageRef
 *   SLOT|groupId|slotId|memberId|day|startMin|endMin|courseCode|activity|venue
 *   MEETING|groupId|meetingId|day|startDate|startTime|endTime|venueName|venueLocation|projectTitle|moduleCode|agendaJson
 *   # comments and blank lines are ignored
 */
public class Database {

    private StudyGroup[] groups = new StudyGroup[16];
    private int groupCount = 0;

    private final Path file;

    public Database(String filePath) throws SlotsyncException.StorageException {
        this.file = Path.of(filePath);
        load();
    }

    // ---- groups ----

    public StudyGroup[] allGroups() {
        StudyGroup[] copy = new StudyGroup[groupCount];
        for (int i = 0; i < groupCount; i++) copy[i] = groups[i];
        return copy;
    }

    public StudyGroup findGroup(String groupId) {
        if (groupId == null) return null;
        for (int i = 0; i < groupCount; i++) {
            if (groups[i].getId().equals(groupId)) return groups[i];
        }
        return null;
    }

    public StudyGroup requireGroup(String groupId) throws SlotsyncException.NotFoundException {
        StudyGroup g = findGroup(groupId);
        if (g == null) throw new SlotsyncException.NotFoundException("Study group not found: " + groupId);
        return g;
    }

    public StudyGroup createGroup(String name, String moduleCode) throws SlotsyncException.StorageException {
        StudyGroup g = new StudyGroup(IdGenerator.nextId("grp"), name, moduleCode);
        addGroup(g);
        save();
        return g;
    }

    private void addGroup(StudyGroup g) {
        if (groupCount == groups.length) {
            StudyGroup[] bigger = new StudyGroup[groups.length * 2];
            for (int i = 0; i < groupCount; i++) bigger[i] = groups[i];
            groups = bigger;
        }
        groups[groupCount++] = g;
    }

    // ---- members / slots / meetings mutations (all persist immediately) ----

    public GroupMember upsertMember(StudyGroup group, String memberId, String memberName)
            throws SlotsyncException.StorageException {
        GroupMember existing = group.findMemberByName(memberName);
        if (existing != null) {
            save();
            return existing;
        }
        GroupMember m = new GroupMember(IdGenerator.nextId("mem"), memberName, memberId);
        group.addMember(m);
        save();
        return m;
    }

    public void addBusySlot(StudyGroup group, BusySlot slot) throws SlotsyncException.StorageException {
        group.addBusySlot(slot);
        save();
    }

    public MeetingSession addMeeting(StudyGroup group, MeetingSession meeting) throws SlotsyncException.StorageException {
        group.addMeeting(meeting);
        save();
        return meeting;
    }

    public MeetingSession findMeeting(String meetingId) {
        for (int gi = 0; gi < groupCount; gi++) {
            StudyGroup g = groups[gi];
            MeetingSession m = g.findMeeting(meetingId);
            if (m != null) return m;
        }
        return null;
    }

    public MeetingSession requireMeeting(String meetingId) throws SlotsyncException.NotFoundException {
        MeetingSession m = findMeeting(meetingId);
        if (m == null) throw new SlotsyncException.NotFoundException("Meeting not found: " + meetingId);
        return m;
    }

    public void save() throws SlotsyncException.StorageException {
        try {
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            try (BufferedWriter w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                for (int gi = 0; gi < groupCount; gi++) {
                    StudyGroup g = groups[gi];
                    w.write(rec("GROUP", g.getId(), g.getName(), g.getModuleCode()));
                    w.newLine();

                    GroupMember[] members = g.getMembers();
                    for (int i = 0; i < g.getMemberCount(); i++) {
                        GroupMember m = members[i];
                        w.write(rec("MEMBER", g.getId(), m.getId(), m.getMemberId(), m.getMemberName(),
                                nullSafe(m.getTimetableImageRef())));
                        w.newLine();
                    }

                    BusySlot[] slots = g.getBusySlots();
                    for (int i = 0; i < g.getBusySlotCount(); i++) {
                        BusySlot s = slots[i];
                        w.write(rec("SLOT", g.getId(), s.getId(), s.getMemberId(),
                                s.getDay().name(), String.valueOf(s.getStartMinutes()),
                                String.valueOf(s.getEndMinutes()), s.getCourseCode(),
                                s.getActivityType().name(), nullSafe(s.getVenue())));
                        w.newLine();
                    }

                    MeetingSession[] meetings = g.getMeetings();
                    for (int i = 0; i < g.getMeetingCount(); i++) {
                        MeetingSession mt = meetings[i];
                        w.write(rec("MEETING", g.getId(), mt.getId(), mt.getDay().name(),
                                mt.getStartDate(), mt.getStartTime(), mt.getEndTime(),
                                nullSafe(mt.getVenueName()), nullSafe(mt.getVenueLocation()),
                                nullSafe(mt.getProjectTitle()), nullSafe(mt.getModuleCode()),
                                nullSafe(mt.getAgendaJson())));
                        w.newLine();
                    }
                }
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new SlotsyncException.StorageException("Failed to save database to " + file, e);
        }
    }

    private void load() throws SlotsyncException.StorageException {
        if (!Files.exists(file)) return; // first run: empty DB, catalog seeds itself
        try (BufferedReader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            String line;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] f = splitRecord(line);
                String type = f[0];
                try {
                    switch (type) {
                        case "GROUP": {
                            StudyGroup g = new StudyGroup(f[1], unesc(f[2]), unesc(f[3]));
                            addGroup(g);
                            break;
                        }
                        case "MEMBER": {
                            StudyGroup g = requireGroupForLoad(f[1]);
                            // f[2]=internal id, f[3]=student number: restore both so
                            // SLOT records saved before a restart still match their member
                            g.addMember(new GroupMember(unesc(f[2]), unesc(f[4]), unesc(f[3])));
                            break;
                        }
                        case "SLOT": {
                            StudyGroup g = requireGroupForLoad(f[1]);
                            g.addBusySlot(new BusySlot(f[2], f[3], Enums.DayOfWeek.valueOf(f[4]),
                                    Integer.parseInt(f[5]), Integer.parseInt(f[6]),
                                    unesc(f[7]), Enums.ActivityType.parse(f[8]), unesc(f[9])));
                            break;
                        }
                        case "MEETING": {
                            StudyGroup g = requireGroupForLoad(f[1]);
                            MeetingSession m = new MeetingSession(f[2], f[1], Enums.DayOfWeek.valueOf(f[3]),
                                    f[4], f[5], f[6]);
                            m.setVenueName(unesc(f[7]));
                            m.setVenueLocation(unesc(f[8]));
                            m.setProjectTitle(unesc(f[9]));
                            m.setModuleCode(unesc(f[10]));
                            m.setAgendaJson(unesc(f[11]));
                            g.addMeeting(m);
                            break;
                        }
                        default:
                            // unknown record type: skip for forward compatibility
                    }
                } catch (Exception corrupt) {
                    System.err.println("Skipping corrupt DB line: " + line);
                }
            }
        } catch (IOException e) {
            throw new SlotsyncException.StorageException("Failed to load database from " + file, e);
        }
    }

    private StudyGroup requireGroupForLoad(String id) {
        StudyGroup g = findGroup(id);
        if (g == null) {
            g = new StudyGroup(id, "(recovered)", "UNKNOWN");
            addGroup(g);
        }
        return g;
    }

    // ---- record helpers ----

    private static String rec(String... fields) {
        StringBuilder sb = new StringBuilder(fields[0]);
        for (int i = 1; i < fields.length; i++) {
            sb.append('|').append(esc(fields[i] == null ? "" : fields[i]));
        }
        return sb.toString();
    }

    private static String esc(String s) {
        return s.replace("|", "\\p").replace("\n", "\\n").replace("\r", "\\r");
    }

    private static String unesc(String s) {
        return s.replace("\\p", "|").replace("\\n", "\n").replace("\\r", "\r");
    }

    private static String nullSafe(String s) {
        return s == null ? "" : s;
    }

    /** Splits on unescaped '|' only. */
    private static String[] splitRecord(String line) {
        String[] tmp = new String[16];
        int count = 0;
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '\\' && i + 1 < line.length() && line.charAt(i + 1) == 'p') {
                cur.append("\\p"); // keep escaped separator for later unescaping
                i++;
            } else if (c == '|') {
                tmp[count++] = cur.toString();
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        tmp[count++] = cur.toString();
        String[] result = new String[count];
        for (int i = 0; i < count; i++) result[i] = tmp[i];
        return result;
    }
}
