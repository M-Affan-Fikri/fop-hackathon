package slotsync;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.concurrent.Executors;

/**
 * Built-in HTTP server (com.sun.net.httpserver - part of the JDK, not a framework).
 * Routes implement the same REST API as before so any frontend can connect.
 */
public class ApiServer {

    private final int port;
    private final Database db;
    private final IlmuClient ilmu;
    private final ScheduleOptimizer optimizer;
    private final CalendarExporter exporter;

    public ApiServer(int port, Database db, IlmuClient ilmu,
                     ScheduleOptimizer optimizer, CalendarExporter exporter) {
        this.port = port;
        this.db = db;
        this.ilmu = ilmu;
        this.optimizer = optimizer;
        this.exporter = exporter;
    }

    public void start() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.setExecutor(Executors.newFixedThreadPool(8));

        server.createContext("/api/v1/groups", this::handleGroups);
        server.createContext("/api/v1/meetings", this::handleMeetings);
        server.createContext("/api/health", this::handleHealth);

        server.start();
    }

    // ================= ROUTING =================

    private void handleGroups(HttpExchange ex) throws IOException {
        try {
            String path = ex.getRequestURI().getPath();
            String method = ex.getRequestMethod();
            if ("OPTIONS".equals(method)) {
                handlePreflight(ex);
                return;
            }
            // /api/v1/groups | /api/v1/groups/{id} | /api/v1/groups/{id}/heatmap
            //                  | /api/v1/groups/{id}/recommendations
            //                  | /api/v1/groups/{id}/timetables/parse
            String[] parts = splitPath(path); // ["api","v1","groups", ...]

            if (parts.length == 3) {
                if ("GET".equals(method)) {
                    sendJson(ex, 200, listGroupsJson());
                    return;
                }
                if ("POST".equals(method)) {
                    JsonUtil.JsonNode body = JsonUtil.parse(readBody(ex));
                    String name = requireText(body, "name");
                    String moduleCode = requireText(body, "moduleCode");
                    StudyGroup g = db.createGroup(name, moduleCode);
                    sendJson(ex, 201, groupJson(g));
                    return;
                }
                methodNotAllowed(ex);
                return;
            }

            if (parts.length >= 4) {
                String groupId = parts[3];
                String sub = parts.length >= 5 ? parts[4] : "";

                if ("GET".equals(method) && sub.isEmpty()) {
                    sendJson(ex, 200, groupJson(db.requireGroup(groupId)));
                    return;
                }
                if ("GET".equals(method) && "heatmap".equals(sub)) {
                    StudyGroup g = db.requireGroup(groupId);
                    sendJson(ex, 200, heatmapJson(g));
                    return;
                }
                if ("GET".equals(method) && "recommendations".equals(sub)) {
                    StudyGroup g = db.requireGroup(groupId);
                    var params = queryPairs(ex.getRequestURI().getRawQuery());
                    int duration = intParam(params, "durationMinutes", 60);
                    int minAttendance = intParam(params, "minAttendancePercent", 100);
                    String preferred = param(params, "preferredDays"); // e.g. "SATURDAY,SUNDAY"
                    String[] days = preferred == null || preferred.isBlank()
                            ? new String[0] : splitCsv(preferred);
                    ScheduleOptimizer.Recommendation[] recs =
                            optimizer.findRecommendations(db, g, duration, days, minAttendance);
                    sendJson(ex, 200, recommendationsJson(groupId, recs));
                    return;
                }
                if ("POST".equals(method) && parts.length == 6 && "timetables".equals(sub)
                        && "parse".equals(parts[5])) {
                    handleTimetableParse(ex, groupId);
                    return;
                }
                methodNotAllowed(ex);
                return;
            }
            sendJson(ex, 404, errorJson("NOT_FOUND", "Unknown route: " + path));
        } catch (SlotsyncException e) {
            sendJson(ex, e.getHttpStatus(), errorJson(errorCode(e), e.getMessage()));
        } catch (Exception e) {
            sendJson(ex, 500, errorJson("INTERNAL_ERROR", "Unexpected server error: " + e.getMessage()));
        } finally {
            ex.close();
        }
    }

    private void handleTimetableParse(HttpExchange ex, String groupId) throws IOException {
        try {
            String contentType = header(ex, "Content-Type");
            if (contentType == null || !contentType.toLowerCase().contains("multipart/form-data")) {
                throw new SlotsyncException.BadRequestException("Expected multipart/form-data with fields: image, memberId, memberName");
            }
            byte[] raw = readAll(ex.getRequestBody());
            if (raw.length > 10 * 1024 * 1024) {
                throw new SlotsyncException.BadRequestException("Image exceeds the 10MB limit");
            }

            Multipart mp = Multipart.parse(contentType, raw);
            String memberId = mp.field("memberId");
            String memberName = mp.field("memberName");
            byte[] image = mp.file("image");
            String imageType = mp.fileContentType("image");

            if (memberName == null || memberName.isBlank()) {
                throw new SlotsyncException.BadRequestException("memberName is required");
            }
            if (image == null || image.length == 0) {
                throw new SlotsyncException.BadRequestException("Timetable image file is required");
            }
            if (imageType == null || !(imageType.equals("image/png") || imageType.equals("image/jpeg") || imageType.equals("image/jpg"))) {
                throw new SlotsyncException.BadRequestException("Unsupported image type: only PNG and JPG screenshots are accepted");
            }

            StudyGroup group = db.requireGroup(groupId);

            // Extract with AI FIRST - if this throws, the member is not saved.
            JsonUtil.JsonNode blocks = ilmu.extractTimetableBlocks(
                    java.util.Base64.getEncoder().encodeToString(image), imageType);

            GroupMember member = db.upsertMember(group, memberId == null ? memberName : memberId, memberName);
            group.removeBusySlotsOfMember(member.getId());

            int saved = 0;
            StringBuilder blocksJson = new StringBuilder();
            for (int i = 0; i < blocks.size(); i++) {
                JsonUtil.JsonNode b = blocks.at(i);
                try {
                    Enums.DayOfWeek day = Enums.DayOfWeek.parse(text(b, "dayOfWeek", null));
                    int start = parseAiTime(text(b, "startTime", null));
                    int end = parseAiTime(text(b, "endTime", null));
                    if (start >= end) continue;
                    BusySlot slot = new BusySlot(IdGenerator.nextId("slot"), member.getId(), day,
                            start, end, text(b, "courseCode", "UNKNOWN"),
                            Enums.ActivityType.parse(text(b, "activityType", "OTHER")),
                            text(b, "venue", "UNKNOWN"));
                    db.addBusySlot(group, slot);
                    if (saved > 0) blocksJson.append(',');
                    blocksJson.append(blockJson(slot));
                    saved++;
                } catch (SlotsyncException.BadRequestException bad) {
                    // skip unparseable AI block
                }
            }

            String json = "{\"memberId\":" + JsonUtil.str(nullSafe(memberId)) +
                    ",\"memberName\":" + JsonUtil.str(memberName) +
                    ",\"blocksParsed\":" + saved +
                    ",\"blocks\":[" + blocksJson + "]}";
            sendJson(ex, 201, json);
        } catch (SlotsyncException e) {
            sendJson(ex, e.getHttpStatus(), errorJson(errorCode(e), e.getMessage()));
        } catch (Exception e) {
            sendJson(ex, 500, errorJson("INTERNAL_ERROR", "Unexpected server error: " + e.getMessage()));
        } finally {
            ex.close();
        }
    }

    private void handleMeetings(HttpExchange ex) throws IOException {
        try {
            String path = ex.getRequestURI().getPath();
            String method = ex.getRequestMethod();
            if ("OPTIONS".equals(method)) {
                handlePreflight(ex);
                return;
            }
            String[] parts = splitPath(path); // ["api","v1","meetings", ...]

            if (parts.length == 3 && "POST".equals(method)) {
                JsonUtil.JsonNode body = JsonUtil.parse(readBody(ex));
                String groupId = requireText(body, "groupId");
                StudyGroup group = db.requireGroup(groupId);
                Enums.DayOfWeek day = Enums.DayOfWeek.parse(text(body, "dayOfWeek", null));
                String startTime = requireText(body, "startTime");
                int duration = intNode(body, "durationMinutes", 60);

                int startMin = ScheduleOptimizer.timeToMinutes(startTime);
                int endMin = startMin + duration;
                LocalDate date = LocalDate.now(java.time.ZoneId.of("Asia/Kuala_Lumpur"));
                while (date.getDayOfWeek() != day.toJavaDay()) {
                    date = date.plusDays(1);
                }
                MeetingSession m = new MeetingSession(IdGenerator.nextId("mtg"), groupId, day,
                        date.toString(), ScheduleOptimizer.minutesToTime(startMin),
                        ScheduleOptimizer.minutesToTime(endMin));
                m.setVenueName(text(body, "venueName", null));
                m.setVenueLocation(text(body, "venueLocation", null));
                db.addMeeting(group, m);

                sendJson(ex, 201, "{\"meetingId\":" + JsonUtil.str(m.getId()) +
                        ",\"start\":" + JsonUtil.str(m.startDateTime().toString().substring(0, 16)) +
                        ",\"end\":" + JsonUtil.str(m.endDateTime().toString().substring(0, 16)) +
                        ",\"calendarUrl\":" + JsonUtil.str("/api/v1/meetings/" + m.getId() + "/calendar.ics") + "}");
                return;
            }

            if (parts.length >= 4) {
                String meetingId = parts[3];
                String sub = parts.length >= 5 ? parts[4] : "";
                MeetingSession meeting = db.requireMeeting(meetingId);

                if ("POST".equals(method) && "agenda".equals(sub)) {
                    JsonUtil.JsonNode body = JsonUtil.parse(readBody(ex));
                    sendJson(ex, 200, generateAgenda(meeting, body));
                    return;
                }
                if ("GET".equals(method) && "calendar.ics".equals(sub)) {
                    JsonUtil.JsonNode agenda = parseAgendaOrNull(meeting.getAgendaJson());
                    byte[] ics = exporter.export(meeting, agenda);
                    ex.getResponseHeaders().set("Content-Type", "text/calendar; charset=utf-8");
                    ex.getResponseHeaders().set("Content-Disposition",
                            "attachment; filename=\"slotsync-meeting-" + meetingId + ".ics\"");
                    applyCors(ex);
                    ex.sendResponseHeaders(200, ics.length);
                    try (OutputStream os = ex.getResponseBody()) {
                        os.write(ics);
                    }
                    return;
                }
                methodNotAllowed(ex);
                return;
            }
            sendJson(ex, 404, errorJson("NOT_FOUND", "Unknown route: " + path));
        } catch (SlotsyncException e) {
            sendJson(ex, e.getHttpStatus(), errorJson(errorCode(e), e.getMessage()));
        } catch (Exception e) {
            sendJson(ex, 500, errorJson("INTERNAL_ERROR", "Unexpected server error: " + e.getMessage()));
        } finally {
            ex.close();
        }
    }

    private void handleHealth(HttpExchange ex) throws IOException {
        sendJson(ex, 200, "{\"status\":\"UP\",\"service\":\"SlotSync UM\",\"groups\":" + db.allGroups().length + "}");
        ex.close();
    }

    // ================= Feature C agenda generation =================

    private String generateAgenda(MeetingSession meeting, JsonUtil.JsonNode body) throws Exception {
        String projectTitle = requireText(body, "projectTitle");
        String moduleCode = text(body, "moduleCode", null);
        String briefNotes = text(body, "briefNotes", null);
        String pastSummary = text(body, "pastMeetingSummary", null);

        StudyGroup group = db.requireGroup(meeting.getGroupId());
        StringBuilder attendees = new StringBuilder();
        GroupMember[] members = group.getMembers();
        for (int i = 0; i < group.getMemberCount(); i++) {
            if (i > 0) attendees.append(", ");
            attendees.append(members[i].getMemberName());
        }

        StringBuilder context = new StringBuilder();
        context.append("Project title: ").append(projectTitle).append("\n");
        if (moduleCode != null) context.append("Module code: ").append(moduleCode).append("\n");
        context.append("Meeting duration: ").append(meeting.durationMinutes()).append(" minutes\n");
        context.append("Attendees: ").append(attendees).append("\n");
        if (briefNotes != null) context.append("Brief notes: ").append(briefNotes).append("\n");
        if (pastSummary != null) context.append("Previous meeting summary: ").append(pastSummary).append("\n");

        JsonUtil.JsonNode agenda = ilmu.generateAgenda(context.toString());

        meeting.setAgendaJson(agenda.toJson());
        if (meeting.getProjectTitle() == null) meeting.setProjectTitle(projectTitle);
        if (meeting.getModuleCode() == null) meeting.setModuleCode(moduleCode);
        db.save();

        return agendaJson(meeting.getId(), agenda);
    }

    // ================= JSON renderers =================

    private String listGroupsJson() {
        StringBuilder sb = new StringBuilder("[");
        StudyGroup[] groups = db.allGroups();
        for (int i = 0; i < groups.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(groupJson(groups[i]));
        }
        return sb.append(']').toString();
    }

    private String groupJson(StudyGroup g) {
        StringBuilder sb = new StringBuilder("{\"groupId\":").append(JsonUtil.str(g.getId()))
                .append(",\"name\":").append(JsonUtil.str(g.getName()))
                .append(",\"moduleCode\":").append(JsonUtil.str(g.getModuleCode()))
                .append(",\"memberCount\":").append(g.getMemberCount())
                .append(",\"members\":[");
        GroupMember[] members = g.getMembers();
        for (int i = 0; i < g.getMemberCount(); i++) {
            if (i > 0) sb.append(',');
            GroupMember m = members[i];
            sb.append("{\"memberId\":").append(JsonUtil.str(m.getMemberId()))
              .append(",\"internalId\":").append(JsonUtil.str(m.getId()))
              .append(",\"memberName\":").append(JsonUtil.str(m.getMemberName()))
              .append(",\"slotCount\":").append(g.busySlotsOfMember(m.getId()).length)
              .append('}');
        }
        sb.append("]}");
        return sb.toString();
    }

    private String blockJson(BusySlot s) {
        return "{\"dayOfWeek\":" + JsonUtil.str(s.getDay().name()) +
                ",\"startTime\":" + JsonUtil.str(ScheduleOptimizer.minutesToTime(s.getStartMinutes())) +
                ",\"endTime\":" + JsonUtil.str(ScheduleOptimizer.minutesToTime(s.getEndMinutes())) +
                ",\"courseCode\":" + JsonUtil.str(s.getCourseCode()) +
                ",\"activityType\":" + JsonUtil.str(s.getActivityType().name()) +
                ",\"venue\":" + JsonUtil.str(nullSafe(s.getVenue())) + "}";
    }

    private String heatmapJson(StudyGroup g) {
        ScheduleOptimizer.DayHeatmap[] days = optimizer.buildHeatmap(g);
        StringBuilder sb = new StringBuilder("{\"groupId\":" + JsonUtil.str(g.getId()) +
                ",\"totalMembers\":" + g.getMemberCount() + ",\"days\":[");
        for (int d = 0; d < days.length; d++) {
            if (d > 0) sb.append(',');
            sb.append("{\"dayOfWeek\":").append(JsonUtil.str(days[d].day)).append(",\"hourlySlots\":[");
            for (int h = 0; h < days[d].hours.length; h++) {
                ScheduleOptimizer.HourSlot slot = days[d].hours[h];
                if (h > 0) sb.append(',');
                sb.append("{\"startTime\":").append(JsonUtil.str(slot.start))
                  .append(",\"endTime\":").append(JsonUtil.str(slot.end))
                  .append(",\"conflictCount\":").append(slot.conflictCount)
                  .append(",\"freeMembers\":").append(stringArray(slot.freeMembers))
                  .append(",\"busyMembers\":").append(stringArray(slot.busyMembers))
                  .append('}');
            }
            sb.append("]}");
        }
        return sb.append("]}").toString();
    }

    private String recommendationsJson(String groupId, ScheduleOptimizer.Recommendation[] recs) {
        StringBuilder sb = new StringBuilder("{\"groupId\":" + JsonUtil.str(groupId) + ",\"recommendations\":[");
        for (int i = 0; i < recs.length; i++) {
            ScheduleOptimizer.Recommendation r = recs[i];
            if (i > 0) sb.append(',');
            sb.append("{\"dayOfWeek\":").append(JsonUtil.str(r.day))
              .append(",\"startTime\":").append(JsonUtil.str(r.startTime))
              .append(",\"endTime\":").append(JsonUtil.str(r.endTime))
              .append(",\"durationMinutes\":").append(r.durationMinutes)
              .append(",\"attendanceCount\":").append(r.attendanceCount)
              .append(",\"attendancePercent\":").append(r.attendancePercent)
              .append(",\"availableMembers\":").append(stringArray(r.availableMembers))
              .append(",\"membersComingFromClass\":").append(stringArray(r.membersComingFromClass))
              .append(",\"originVenues\":").append(stringArray(r.originVenues))
              .append(",\"recommendedVenues\":[");
            for (int v = 0; v < r.venues.length; v++) {
                ScheduleOptimizer.VenueRecommendation vr = r.venues[v];
                if (v > 0) sb.append(',');
                sb.append("{\"venueName\":").append(JsonUtil.str(vr.venueName))
                  .append(",\"zone\":").append(JsonUtil.str(vr.zone))
                  .append(",\"spaceDescription\":").append(JsonUtil.str(vr.spaceDescription))
                  .append(",\"distanceScore\":").append(vr.distanceScore)
                  .append(",\"justification\":").append(JsonUtil.str(vr.justification))
                  .append('}');
            }
            sb.append("]}");
        }
        return sb.append("]}").toString();
    }

    private String agendaJson(String meetingId, JsonUtil.JsonNode agenda) {
        StringBuilder sb = new StringBuilder("{\"meetingId\":").append(JsonUtil.str(meetingId));
        JsonUtil.JsonNode title = agenda.get("meetingTitle");
        sb.append(",\"meetingTitle\":").append(title == null ? "null" : JsonUtil.str(title.asTextOr("")));
        JsonUtil.JsonNode items = agenda.get("agenda");
        sb.append(",\"agenda\":[");
        if (items != null && items.isArray()) {
            for (int i = 0; i < items.size(); i++) {
                if (i > 0) sb.append(',');
                JsonUtil.JsonNode it = items.at(i);
                sb.append("{\"order\":").append(it.get("order") == null ? (i + 1) : it.get("order").asIntOr(i + 1))
                  .append(",\"topic\":").append(jsonTextField(it, "topic"))
                  .append(",\"description\":").append(jsonTextField(it, "description"))
                  .append(",\"allocatedMinutes\":").append(it.get("allocatedMinutes") == null ? 0 : it.get("allocatedMinutes").asIntOr(0))
                  .append('}');
            }
        }
        JsonUtil.JsonNode actions = agenda.get("actionItems");
        sb.append("],\"actionItems\":[");
        if (actions != null && actions.isArray()) {
            for (int i = 0; i < actions.size(); i++) {
                if (i > 0) sb.append(',');
                JsonUtil.JsonNode it = actions.at(i);
                sb.append("{\"assignee\":").append(jsonTextField(it, "assignee"))
                  .append(",\"taskDescription\":").append(jsonTextField(it, "taskDescription"))
                  .append(",\"dueDate\":").append(jsonTextField(it, "dueDate"))
                  .append('}');
            }
        }
        return sb.append("]}").toString();
    }

    private String jsonTextField(JsonUtil.JsonNode node, String key) {
        JsonUtil.JsonNode v = node.get(key);
        return v == null ? "null" : JsonUtil.str(v.asTextOr(""));
    }

    private static String stringArray(String[] arr) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < arr.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(JsonUtil.str(arr[i]));
        }
        return sb.append(']').toString();
    }

    // ================= small helpers =================

    private JsonUtil.JsonNode parseAgendaOrNull(String agendaJson) {
        if (agendaJson == null || agendaJson.isBlank()) return null;
        try {
            return JsonUtil.parse(agendaJson);
        } catch (SlotsyncException e) {
            return null;
        }
    }

    private static String errorCode(SlotsyncException e) {
        return switch (e.getHttpStatus()) {
            case 400 -> "BAD_REQUEST";
            case 404 -> "NOT_FOUND";
            case 422 -> "BUSINESS_RULE_VIOLATED";
            case 502 -> "AI_SERVICE_UNAVAILABLE";
            default -> "ERROR";
        };
    }

    private static String requireText(JsonUtil.JsonNode body, String key)
            throws SlotsyncException.BadRequestException {
        JsonUtil.JsonNode v = body.get(key);
        if (v == null || v.asTextOr("").isBlank()) {
            throw new SlotsyncException.BadRequestException(key + " is required");
        }
        return v.asText();
    }

    private static String text(JsonUtil.JsonNode body, String key, String fallback) {
        JsonUtil.JsonNode v = body.get(key);
        if (v == null || v.isNull()) return fallback;
        return v.asTextOr(fallback);
    }

    private static int intNode(JsonUtil.JsonNode body, String key, int fallback) {
        JsonUtil.JsonNode v = body.get(key);
        return v == null ? fallback : v.asIntOr(fallback);
    }

    private static String param(String[] pairs, String name) {
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            if (pairs[i].equals(name)) return pairs[i + 1];
        }
        return null;
    }

    private static int intParam(String[] pairs, String name, int fallback) throws SlotsyncException.BadRequestException {
        String v = param(pairs, name);
        if (v == null) return fallback;
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            throw new SlotsyncException.BadRequestException(name + " must be an integer");
        }
    }

    private static String[] queryPairs(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) return new String[0];
        String[] segments = rawQuery.split("&");
        String[] result = new String[segments.length * 2];
        int n = 0;
        for (int i = 0; i < segments.length; i++) {
            int eq = segments[i].indexOf('=');
            if (eq < 0) {
                result[n++] = urlDecode(segments[i]);
                result[n++] = "";
            } else {
                result[n++] = urlDecode(segments[i].substring(0, eq));
                result[n++] = urlDecode(segments[i].substring(eq + 1));
            }
        }
        String[] exact = new String[n];
        for (int i = 0; i < n; i++) exact[i] = result[i];
        return exact;
    }

    private static String urlDecode(String s) {
        return java.net.URLDecoder.decode(s, StandardCharsets.UTF_8);
    }

    private static String[] splitCsv(String s) {
        String[] segments = s.split(",");
        int n = 0;
        for (int i = 0; i < segments.length; i++) {
            if (!segments[i].isBlank()) n++;
        }
        String[] result = new String[n];
        int w = 0;
        for (int i = 0; i < segments.length; i++) {
            if (!segments[i].isBlank()) result[w++] = segments[i].trim();
        }
        return result;
    }

    private static String[] splitPath(String path) {
        String[] segments = path.split("/");
        int n = 0;
        for (int i = 0; i < segments.length; i++) {
            if (!segments[i].isBlank()) n++;
        }
        String[] result = new String[n];
        int w = 0;
        for (int i = 0; i < segments.length; i++) {
            if (!segments[i].isBlank()) result[w++] = segments[i];
        }
        return result;
    }

    private static int parseAiTime(String raw) throws SlotsyncException.BadRequestException {
        if (raw == null || raw.isBlank()) throw new SlotsyncException.BadRequestException("Missing time in AI block");
        String t = raw.trim().replace('.', ':').toUpperCase();
        // handle "9:00AM" / "0830" / "8.30"
        int amPm = 0;
        if (t.endsWith("AM")) { amPm = 0; t = t.substring(0, t.length() - 2).trim(); }
        else if (t.endsWith("PM")) { amPm = 12; t = t.substring(0, t.length() - 2).trim(); }
        if (!t.contains(":")) {
            if (t.length() == 3 || t.length() == 4) {
                t = t.substring(0, t.length() - 2) + ":" + t.substring(t.length() - 2);
            } else {
                throw new SlotsyncException.BadRequestException("Unparseable AI time: " + raw);
            }
        }
        int minutes = ScheduleOptimizer.timeToMinutes(t);
        if (amPm == 12 && minutes < 12 * 60) minutes += 12 * 60;
        // Guard against the AI misreading ambiguous 12-hour headers as early morning:
        // a 1:00-7:00 "class" on a timetable whose hours run 8-22 is really PM.
        if (amPm == 0 && minutes >= 1 * 60 && minutes < 8 * 60) {
            minutes += 12 * 60; // e.g. "1:00" -> 13:00, "5:00" -> 17:00
            if (minutes >= 24 * 60) minutes -= 24 * 60;
        }
        if (minutes >= 24 * 60) minutes -= 24 * 60;
        return minutes;
    }

    private static String nullSafe(String s) {
        return s == null ? "" : s;
    }

    private static String header(HttpExchange ex, String name) {
        return ex.getRequestHeaders().getFirst(name);
    }

    private static String readBody(HttpExchange ex) throws IOException {
        return new String(readAll(ex.getRequestBody()), StandardCharsets.UTF_8);
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toByteArray();
    }

    private static void methodNotAllowed(HttpExchange ex) throws IOException {
        sendJson(ex, 405, "{\"error\":\"METHOD_NOT_ALLOWED\"}");
    }

    private static String errorJson(String code, String message) {
        return "{\"error\":" + JsonUtil.str(code) + ",\"message\":" + JsonUtil.str(message == null ? "" : message) + "}";
    }

    private static void sendJson(HttpExchange ex, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        applyCors(ex);
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    // CORS support so a browser frontend (e.g. http://localhost:5500) can call this API.
    private static void applyCors(HttpExchange ex) {
        ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        ex.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        ex.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type");
    }

    private static void handlePreflight(HttpExchange ex) throws IOException {
        applyCors(ex);
        ex.sendResponseHeaders(204, -1);
        ex.close();
    }
}
