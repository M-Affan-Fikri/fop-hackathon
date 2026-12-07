package slotsync;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Feature C: RFC 5545 iCalendar export.
 */
public class CalendarExporter {

    private static final DateTimeFormatter ICS = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss");
    private static final String CRLF = "\r\n";

    public byte[] export(MeetingSession meeting, JsonUtil.JsonNode agenda) {
        ZoneId kl = ZoneId.of("Asia/Kuala_Lumpur");
        String stamp = LocalDateTime.now(ZoneId.of("UTC")).format(ICS) + "Z";

        StringBuilder sb = new StringBuilder();
        line(sb, "BEGIN:VCALENDAR");
        line(sb, "VERSION:2.0");
        line(sb, "PRODID:-//SlotSync UM//EN");
        line(sb, "CALSCALE:GREGORIAN");
        line(sb, "METHOD:PUBLISH");
        line(sb, "BEGIN:VEVENT");
        line(sb, "UID:" + meeting.getId() + "@slotsync-um");
        line(sb, "DTSTAMP:" + stamp);
        line(sb, "DTSTART;TZID=" + kl.getId() + ":" + meeting.startDateTime().format(ICS));
        line(sb, "DTEND;TZID=" + kl.getId() + ":" + meeting.endDateTime().format(ICS));

        String title = "Group Meeting";
        if (meeting.getProjectTitle() != null && !meeting.getProjectTitle().isBlank()) {
            title = meeting.getProjectTitle();
        }
        if (agenda != null && agenda.get("meetingTitle") != null) {
            title = agenda.get("meetingTitle").asTextOr(title);
        }
        line(sb, "SUMMARY:" + escape(title));
        line(sb, "LOCATION:" + escape(buildLocation(meeting)));
        line(sb, "DESCRIPTION:" + escape(buildDescription(meeting, agenda)));
        line(sb, "END:VEVENT");
        line(sb, "END:VCALENDAR");
        return sb.toString().getBytes();
    }

    private String buildLocation(MeetingSession meeting) {
        String base = meeting.getVenueName() == null || meeting.getVenueName().isBlank()
                ? "Universiti Malaya"
                : meeting.getVenueName() + ", Universiti Malaya";
        if (meeting.getVenueLocation() != null && !meeting.getVenueLocation().isBlank()) {
            base = meeting.getVenueName() + ", " + meeting.getVenueLocation() + ", Universiti Malaya";
        }
        return base;
    }

    private String buildDescription(MeetingSession meeting, JsonUtil.JsonNode agenda) {
        StringBuilder sb = new StringBuilder();
        if (meeting.getProjectTitle() != null) {
            sb.append("Project: ").append(meeting.getProjectTitle()).append("\\n");
        }
        if (meeting.getModuleCode() != null) {
            sb.append("Module: ").append(meeting.getModuleCode()).append("\\n");
        }
        if (agenda != null) {
            JsonUtil.JsonNode items = agenda.get("agenda");
            if (items != null && items.isArray() && items.size() > 0) {
                sb.append("\\nAGENDA:\\n");
                for (int i = 0; i < items.size(); i++) {
                    JsonUtil.JsonNode item = items.at(i);
                    sb.append(item.get("order") == null ? (i + 1) : item.get("order").asIntOr(i + 1))
                      .append(". ").append(item.get("topic") == null ? "" : item.get("topic").asTextOr(""))
                      .append(" (").append(item.get("allocatedMinutes") == null ? 0 : item.get("allocatedMinutes").asIntOr(0))
                      .append(" min)\\n");
                }
            }
            JsonUtil.JsonNode actions = agenda.get("actionItems");
            if (actions != null && actions.isArray() && actions.size() > 0) {
                sb.append("\\nACTION ITEMS:\\n");
                for (int i = 0; i < actions.size(); i++) {
                    JsonUtil.JsonNode item = actions.at(i);
                    String assignee = item.get("assignee") == null ? "" : item.get("assignee").asTextOr("");
                    String due = item.get("dueDate") == null ? "" : item.get("dueDate").asTextOr("");
                    sb.append("- ").append(item.get("taskDescription") == null ? "" : item.get("taskDescription").asTextOr(""));
                    if (!due.isBlank()) {
                        sb.append(" [").append(assignee).append(", due ").append(due).append("]");
                    } else if (!assignee.isBlank()) {
                        sb.append(" [").append(assignee).append("]");
                    }
                    sb.append("\\n");
                }
            }
        }
        if (sb.length() == 0) sb.append("Scheduled via SlotSync UM");
        return sb.toString();
    }

    private static void line(StringBuilder sb, String line) {
        sb.append(line).append(CRLF);
    }

    private static String escape(String text) {
        return text.replace("\\", "\\\\")
                .replace(";", "\\;")
                .replace(",", "\\,")
                .replace("\r\n", "\\n")
                .replace("\n", "\\n");
    }
}
