package slotsync;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * AI FEATURE: client for the ILMU Console API (OpenAI-compatible /chat/completions).
 * Used for (a) multimodal vision extraction of MAYA timetable screenshots and
 * (b) structured agenda / action-item generation.
 * Built on java.net.http - no third-party libraries. Retry with backoff on 5xx/429.
 */
public class IlmuClient {

    private static final String TIMETABLE_SYSTEM_PROMPT =
            "You are a precise timetable extraction engine for Universiti Malaya (UM) student timetables. " +
            "You will be given a screenshot of a student's class timetable (MAYA screenshot or a custom timetable image). " +
            "The image may have a light OR dark background; colored class blocks sit on top of it. " +
            "STRATEGY: Most timetable blocks PRINT their own time range inside them (e.g. '08:00 - 10:00'). " +
            "READ THE TEXT INSIDE EACH COLORED BLOCK and use that printed time range as the primary source of truth. " +
            "Only fall back to estimating from column positions when a block has no printed times. " +
            "Extract EVERY occupied class block visible in the timetable. " +
            "For each block return an object with exactly these fields: " +
            "dayOfWeek (MONDAY..SUNDAY), startTime (HH:mm 24-hour), endTime (HH:mm 24-hour), " +
            "courseCode (e.g. WIA2001; it is the first token of the block title, e.g. 'GUL1001' from 'GUL1001 - EMBRACE@UMLEADER (15)'), " +
            "activityType (LECTURE, TUTORIAL, LAB, SEMINAR, OTHER; it follows the '|' in the block, e.g. 'ONLINE | LECTURE'), " +
            "venue (the text before the '|', e.g. 'DK1', 'ONLINE', 'MM1'). " +
            "TIME CONVERSION RULE: University classes take place during daytime/evening hours (08:00 to 22:00). " +
            "If a column header uses 12-hour times without AM/PM like '1:00 - 2:00', '3:00 - 4:00', or '5:00 - 7:00', " +
            "ALWAYS convert them to 24-hour afternoon/evening times ('13:00 - 14:00', '15:00 - 16:00', '17:00 - 19:00'), " +
            "NEVER early morning (01:00-07:00). " +
            "SPAN RULE: If a colored class block spans horizontally across multiple time columns " +
            "(e.g., spanning both '8:00 - 9:00' and '9:00 - 10:00'), set startTime to the start of the first spanned column " +
            "('08:00') and endTime to the end of the last spanned column ('10:00'). " +
            "FULL EXTENT RULE: measure where the colored rectangle STARTS and where it ENDS. " +
            "Never clip a block to a single column - a block printed '08:00 - 10:00' MUST be reported as startTime '08:00', " +
            "endTime '10:00' (2 hours), and a block printed '11:00 - 14:00' as '11:00' to '14:00' (3 hours). " +
            "Copy the printed times exactly; do not round, truncate, or shift them. " +
            "Return ONLY a JSON object of the form {\"blocks\":[...]} - no markdown fences, no commentary. " +
            "Do not invent blocks; if no timetable is visible return {\"blocks\":[]}.";

    private static final String AGENDA_SYSTEM_PROMPT =
            "You are a student project meeting planner for Universiti Malaya group study sessions. " +
            "Given the meeting context, produce a concise meeting agenda and assigned action items. " +
            "Return ONLY JSON of the shape {\"meetingTitle\":\"...\",\"agenda\":[{\"order\":1,\"topic\":\"...\"," +
            "\"description\":\"...\",\"allocatedMinutes\":10}],\"actionItems\":[{\"assignee\":\"member name\"," +
            "\"taskDescription\":\"...\",\"dueDate\":\"YYYY-MM-DD\"}]} " +
            "Keep the agenda to 3-6 items whose allocated minutes sum to the meeting duration. " +
            "Use the provided attendee names for assignees. " +
            "DUE DATE RULE: Only include dueDate if the user context explicitly mentions a real deadline date. " +
            "NEVER invent, guess, or backdate due dates. If no explicit deadline is given, set dueDate to an empty string \"\" " +
            "for every action item.";

    private final HttpClient http;
    private final String baseUrl;
    private final String apiKey;
    private final String model;
    private final String visionModel;
    private static final int MAX_RETRIES = 3;

    public IlmuClient(String baseUrl, String apiKey, String model, String visionModel) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.apiKey = apiKey;
        this.model = model;
        this.visionModel = visionModel;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
    }

    // ---- Feature A: vision timetable extraction ----

    /**
     * Sends a base64 image to the ILMU vision model; returns the parsed "blocks" node.
     */
    public JsonUtil.JsonNode extractTimetableBlocks(String base64Image, String mimeType)
            throws SlotsyncException.AiServiceException, SlotsyncException.BadRequestException {
        String urlField = "data:" + mimeType + ";base64," + base64Image;
        String payload =
                "{\"model\":" + JsonUtil.str(visionModel) +
                ",\"temperature\":0.1" +
                ",\"messages\":[" +
                "{\"role\":\"system\",\"content\":" + JsonUtil.str(TIMETABLE_SYSTEM_PROMPT) + "}," +
                "{\"role\":\"user\",\"content\":[" +
                "{\"type\":\"text\",\"text\":" + JsonUtil.str("Extract all occupied class blocks from this UM MAYA timetable screenshot.") + "}," +
                "{\"type\":\"image_url\",\"image_url\":{\"url\":" + JsonUtil.str(urlField) + "}}" +
                "]}]}";

        String content = chatWithRetry(payload, "timetable extraction");
        System.err.println("[ILMU] timetable content: " + truncate(content, 2000));
        JsonUtil.JsonNode root = JsonUtil.parse(JsonUtil.extractJsonSpan(content));
        JsonUtil.JsonNode blocks = root.get("blocks");
        if (blocks == null) {
            if (root.isArray()) return root;
            throw new SlotsyncException.AiServiceException("ILMU response JSON is missing field 'blocks'");
        }
        return blocks;
    }

    // ---- Feature C: agenda generation ----

    /**
     * Generates the agenda JSON object (meetingTitle, agenda[], actionItems[]).
     */
    public JsonUtil.JsonNode generateAgenda(String userContext)
            throws SlotsyncException.AiServiceException, SlotsyncException.BadRequestException {
        String payload =
                "{\"model\":" + JsonUtil.str(model) +
                ",\"temperature\":0.4" +
                ",\"response_format\":{\"type\":\"json_object\"}" +
                ",\"messages\":[" +
                "{\"role\":\"system\",\"content\":" + JsonUtil.str(AGENDA_SYSTEM_PROMPT) + "}," +
                "{\"role\":\"user\",\"content\":" + JsonUtil.str(userContext) + "}" +
                "]}";

        String content = chatWithRetry(payload, "agenda generation");
        return JsonUtil.parse(JsonUtil.extractJsonSpan(content));
    }

    // ---- core call + retry ----

    private String chatWithRetry(String payload, String operation)
            throws SlotsyncException.AiServiceException, SlotsyncException.BadRequestException {
        SlotsyncException.AiServiceException last = null;

        for (int attempt = 1; attempt <= MAX_RETRIES; attempt++) {
            try {
                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/chat/completions"))
                        .timeout(Duration.ofSeconds(90))
                        .header("Authorization", "Bearer " + apiKey)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(payload))
                        .build();

                HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
                int status = response.statusCode();
                System.err.println("[ILMU] " + operation + " attempt " + attempt + " -> HTTP " + status);
                System.err.println("[ILMU] raw body: " + truncate(response.body(), 4000));
                if (status >= 400 && status < 500 && status != 429) {
                    throw new SlotsyncException.AiServiceException(
                            "ILMU API rejected the request (" + status + "): " + truncate(response.body()));
                }
                if (status < 200 || status >= 300) {
                    throw new SlotsyncException.AiServiceException("ILMU API error " + status);
                }

                JsonUtil.JsonNode body = JsonUtil.parse(response.body());
                JsonUtil.JsonNode choices = body.get("choices");
                if (choices == null || choices.size() == 0) {
                    throw new SlotsyncException.AiServiceException("ILMU API returned no choices");
                }
                JsonUtil.JsonNode message = choices.at(0).get("message");
                JsonUtil.JsonNode content = message == null ? null : message.get("content");
                if (content == null || content.asTextOr("").isBlank()) {
                    throw new SlotsyncException.AiServiceException("ILMU API returned an empty completion");
                }
                return content.asText();

            } catch (SlotsyncException.AiServiceException e) {
                throw e; // already-classified failure: retry loop only handles transport errors
            } catch (IOException e) {
                last = new SlotsyncException.AiServiceException("ILMU API transport failure: " + e.getMessage(), e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new SlotsyncException.AiServiceException("Interrupted during ILMU API call", e);
            }

            if (attempt < MAX_RETRIES) {
                sleepQuietly(500L * (1L << (attempt - 1)));
            }
        }
        throw new SlotsyncException.AiServiceException(
                "ILMU API " + operation + " failed after " + MAX_RETRIES + " attempts", last);
    }

    private void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "...(truncated)";
    }

    private static String truncate(String s) {
        return truncate(s, 200);
    }
}
