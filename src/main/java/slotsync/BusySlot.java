package slotsync;

/**
 * One occupied class block parsed from a MAYA timetable.
 * Times stored as minutes-from-midnight ints for simple array-based math.
 */
public class BusySlot {

    private final String id;
    private final String memberId;
    private final Enums.DayOfWeek day;
    private final int startMinutes; // e.g. 9*60 = 540
    private final int endMinutes;
    private final String courseCode;
    private final Enums.ActivityType activityType;
    private final String venue;

    public BusySlot(String id, String memberId, Enums.DayOfWeek day,
                    int startMinutes, int endMinutes, String courseCode,
                    Enums.ActivityType activityType, String venue) {
        this.id = id;
        this.memberId = memberId;
        this.day = day;
        this.startMinutes = startMinutes;
        this.endMinutes = endMinutes;
        this.courseCode = courseCode;
        this.activityType = activityType;
        this.venue = venue;
    }

    public boolean overlaps(int fromMinutes, int toMinutes) {
        return startMinutes < toMinutes && endMinutes > fromMinutes;
    }

    /** True if this class ended shortly before windowStart (member is walking over from it). */
    public boolean endsJustBefore(int windowStartMinutes, int maxGapMinutes) {
        return endMinutes <= windowStartMinutes && windowStartMinutes - endMinutes < maxGapMinutes;
    }

    public String getId() { return id; }
    public String getMemberId() { return memberId; }
    public Enums.DayOfWeek getDay() { return day; }
    public int getStartMinutes() { return startMinutes; }
    public int getEndMinutes() { return endMinutes; }
    public String getCourseCode() { return courseCode; }
    public Enums.ActivityType getActivityType() { return activityType; }
    public String getVenue() { return venue; }
}
