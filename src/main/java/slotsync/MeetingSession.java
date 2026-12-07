package slotsync;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * A confirmed meeting session.
 */
public class MeetingSession {

    private final String id;
    private final String groupId;
    private final Enums.DayOfWeek day;
    private final String startDate; // ISO yyyy-MM-dd
    private final String startTime; // HH:mm
    private final String endTime;   // HH:mm
    private String venueName;
    private String venueLocation;
    private String projectTitle;
    private String moduleCode;
    private String agendaJson; // raw JSON string produced by ILMU, saved for .ics export

    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    public MeetingSession(String id, String groupId, Enums.DayOfWeek day,
                          String startDate, String startTime, String endTime) {
        this.id = id;
        this.groupId = groupId;
        this.day = day;
        this.startDate = startDate;
        this.startTime = startTime;
        this.endTime = endTime;
    }

    public LocalDateTime startDateTime() {
        return LocalDateTime.parse(startDate + "T" + startTime + ":00");
    }

    public LocalDateTime endDateTime() {
        return LocalDateTime.parse(startDate + "T" + endTime + ":00");
    }

    public long durationMinutes() {
        return java.time.Duration.between(startDateTime(), endDateTime()).toMinutes();
    }

    public String getId() { return id; }
    public String getGroupId() { return groupId; }
    public Enums.DayOfWeek getDay() { return day; }
    public String getStartDate() { return startDate; }
    public String getStartTime() { return startTime; }
    public String getEndTime() { return endTime; }
    public String getVenueName() { return venueName; }
    public void setVenueName(String venueName) { this.venueName = venueName; }
    public String getVenueLocation() { return venueLocation; }
    public void setVenueLocation(String venueLocation) { this.venueLocation = venueLocation; }
    public String getProjectTitle() { return projectTitle; }
    public void setProjectTitle(String projectTitle) { this.projectTitle = projectTitle; }
    public String getModuleCode() { return moduleCode; }
    public void setModuleCode(String moduleCode) { this.moduleCode = moduleCode; }
    public String getAgendaJson() { return agendaJson; }
    public void setAgendaJson(String agendaJson) { this.agendaJson = agendaJson; }
}
