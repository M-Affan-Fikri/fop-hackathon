package slotsync;

/**
 * A study group. Holds members and busy slots in plain arrays with counters.
 */
public class StudyGroup {

    private final String id;
    private String name;
    private String moduleCode;

    private GroupMember[] members = new GroupMember[20];
    private int memberCount = 0;

    private BusySlot[] busySlots = new BusySlot[100];
    private int busySlotCount = 0;

    private MeetingSession[] meetings = new MeetingSession[20];
    private int meetingCount = 0;

    public StudyGroup(String id, String name, String moduleCode) {
        this.id = id;
        this.name = name;
        this.moduleCode = moduleCode;
    }

    // ---- members ----

    public GroupMember findMemberByName(String name) {
        for (int i = 0; i < memberCount; i++) {
            if (members[i].getMemberName().equalsIgnoreCase(name)) return members[i];
        }
        return null;
    }

    public void addMember(GroupMember m) {
        if (memberCount == members.length) {
            GroupMember[] bigger = new GroupMember[members.length * 2];
            arrayCopyMembers(members, bigger, memberCount);
            members = bigger;
        }
        members[memberCount++] = m;
    }

    private static void arrayCopyMembers(GroupMember[] src, GroupMember[] dst, int len) {
        for (int i = 0; i < len; i++) dst[i] = src[i];
    }

    // ---- busy slots ----

    public void addBusySlot(BusySlot s) {
        if (busySlotCount == busySlots.length) {
            BusySlot[] bigger = new BusySlot[busySlots.length * 2];
            for (int i = 0; i < busySlotCount; i++) bigger[i] = busySlots[i];
            busySlots = bigger;
        }
        busySlots[busySlotCount++] = s;
    }

    /** Removes all busy slots for one member (used when re-uploading a timetable). */
    public int removeBusySlotsOfMember(String memberId) {
        int removed = 0;
        int write = 0;
        for (int i = 0; i < busySlotCount; i++) {
            if (busySlots[i].getMemberId().equals(memberId)) {
                removed++;
            } else {
                busySlots[write++] = busySlots[i];
            }
        }
        for (int i = write; i < busySlotCount; i++) busySlots[i] = null;
        busySlotCount = write;
        return removed;
    }

    /** Returns a new array of just this member's slots. */
    public BusySlot[] busySlotsOfMember(String memberId) {
        int n = 0;
        for (int i = 0; i < busySlotCount; i++) {
            if (busySlots[i].getMemberId().equals(memberId)) n++;
        }
        BusySlot[] result = new BusySlot[n];
        int w = 0;
        for (int i = 0; i < busySlotCount; i++) {
            if (busySlots[i].getMemberId().equals(memberId)) result[w++] = busySlots[i];
        }
        return result;
    }

    /** Returns all slots on one day (new array, does not expose internal state). */
    public BusySlot[] busySlotsOnDay(Enums.DayOfWeek day) {
        int n = 0;
        for (int i = 0; i < busySlotCount; i++) {
            if (busySlots[i].getDay() == day) n++;
        }
        BusySlot[] result = new BusySlot[n];
        int w = 0;
        for (int i = 0; i < busySlotCount; i++) {
            if (busySlots[i].getDay() == day) result[w++] = busySlots[i];
        }
        return result;
    }

    // ---- meetings ----

    public void addMeeting(MeetingSession m) {
        if (meetingCount == meetings.length) {
            MeetingSession[] bigger = new MeetingSession[meetings.length * 2];
            for (int i = 0; i < meetingCount; i++) bigger[i] = meetings[i];
            meetings = bigger;
        }
        meetings[meetingCount++] = m;
    }

    public MeetingSession findMeeting(String meetingId) {
        for (int i = 0; i < meetingCount; i++) {
            if (meetings[i].getId().equals(meetingId)) return meetings[i];
        }
        return null;
    }

    // ---- getters / setters ----

    public String getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getModuleCode() { return moduleCode; }
    public void setModuleCode(String moduleCode) { this.moduleCode = moduleCode; }
    public GroupMember[] getMembers() { return members; }
    public int getMemberCount() { return memberCount; }
    public BusySlot[] getBusySlots() { return busySlots; }
    public int getBusySlotCount() { return busySlotCount; }
    public MeetingSession[] getMeetings() { return meetings; }
    public int getMeetingCount() { return meetingCount; }
}
