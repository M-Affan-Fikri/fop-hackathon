package slotsync;

/**
 * A member of a study group.
 */
public class GroupMember {

    private final String id;
    private final String memberName;
    private String memberId;       // student id e.g. 23101234
    private String timetableImageRef;

    public GroupMember(String id, String memberName, String memberId) {
        this.id = id;
        this.memberName = memberName;
        this.memberId = memberId;
    }

    public String getId() { return id; }
    public String getMemberName() { return memberName; }
    public String getMemberId() { return memberId; }
    public String getTimetableImageRef() { return timetableImageRef; }
    public void setTimetableImageRef(String ref) { this.timetableImageRef = ref; }
}
