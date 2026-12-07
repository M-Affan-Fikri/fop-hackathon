package slotsync;

/**
 * Minimal hand-rolled JSON parser and writer (no external libraries,
 * no java.util collections - parse trees use parallel plain arrays).
 */
public final class JsonUtil {

    private JsonUtil() {}

    // ================= PARSING =================

    /** Minimal JSON value node: type-tagged union with parallel arrays for objects. */
    public static final class JsonNode {
        static final int OBJECT = 0, ARRAY = 1, STRING = 2, NUMBER = 3, BOOL = 4, NULL = 5;

        final int type;
        final String[] keys;     // object
        final JsonNode[] values; // object / array
        final String str;        // string
        final double num;        // number
        final boolean bool;

        JsonNode(int type, String[] keys, JsonNode[] values, String str, double num, boolean bool) {
            this.type = type;
            this.keys = keys;
            this.values = values;
            this.str = str;
            this.num = num;
            this.bool = bool;
        }

        public boolean isObject() { return type == OBJECT; }
        public boolean isArray() { return type == ARRAY; }
        public boolean isString() { return type == STRING; }
        public boolean isNull() { return type == NULL; }

        /** Serializes this node back to compact JSON text (arrays + counters, no collections). */
        public String toJson() {
            StringBuilder sb = new StringBuilder();
            writeJson(sb, this);
            return sb.toString();
        }

        private static void writeJson(StringBuilder sb, JsonNode node) {
            if (node == null || node.type == NULL) { sb.append("null"); return; }
            if (node.type == OBJECT) {
                sb.append('{');
                for (int i = 0; i < node.size(); i++) {
                    if (i > 0) sb.append(',');
                    sb.append(str(node.keys[i])).append(':');
                    writeJson(sb, node.values[i]);
                }
                sb.append('}');
            } else if (node.type == ARRAY) {
                sb.append('[');
                for (int i = 0; i < node.size(); i++) {
                    if (i > 0) sb.append(',');
                    writeJson(sb, node.values[i]);
                }
                sb.append(']');
            } else if (node.type == STRING) {
                sb.append(str(node.str));
            } else if (node.type == NUMBER) {
                double d = node.num;
                if (d == Math.rint(d) && !Double.isInfinite(d) && Math.abs(d) < 1e15) {
                    sb.append((long) d);
                } else {
                    sb.append(d);
                }
            } else {
                sb.append(node.bool ? "true" : "false");
            }
        }

        public int size() {
            return values == null ? 0 : values.length;
        }

        public JsonNode get(String key) {
            if (type != OBJECT || keys == null) return null;
            for (int i = 0; i < keys.length; i++) {
                if (keys[i].equals(key)) return values[i];
            }
            return null;
        }

        public JsonNode at(int index) {
            if (type != ARRAY || values == null || index < 0 || index >= values.length) return null;
            return values[index];
        }

        public String asText() {
            if (type == STRING) return str;
            if (type == NUMBER) return trimNum(num);
            if (type == BOOL) return String.valueOf(bool);
            if (type == NULL) return null;
            return "";
        }

        public String asTextOr(String fallback) {
            String t = asText();
            return (t == null || t.isEmpty()) ? fallback : t;
        }

        public int asIntOr(int fallback) {
            if (type == NUMBER) return (int) num;
            if (type == STRING) {
                try { return Integer.parseInt(str.trim()); } catch (NumberFormatException e) { return fallback; }
            }
            return fallback;
        }

        private static String trimNum(double d) {
            if (d == Math.rint(d) && Math.abs(d) < 1e15) return String.valueOf((long) d);
            return String.valueOf(d);
        }
    }

    public static JsonNode parse(String text) throws SlotsyncException.AiServiceException {
        Parser p = new Parser(text);
        p.skipWs();
        JsonNode node = p.parseValue();
        p.skipWs();
        if (!p.done()) throw new SlotsyncException.AiServiceException("Trailing characters after JSON value");
        return node;
    }

    private static final class Parser {
        private final String s;
        private int pos = 0;

        Parser(String s) { this.s = s; }

        boolean done() { return pos >= s.length(); }

        void skipWs() {
            while (!done()) {
                char c = s.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') pos++;
                else break;
            }
        }

        JsonNode parseValue() throws SlotsyncException.AiServiceException {
            if (done()) throw new SlotsyncException.AiServiceException("Unexpected end of JSON");
            char c = s.charAt(pos);
            switch (c) {
                case '{': return parseObject();
                case '[': return parseArray();
                case '"': return new JsonNode(JsonNode.STRING, null, null, parseString(), 0, false);
                case 't': expect("true"); return new JsonNode(JsonNode.BOOL, null, null, null, 0, true);
                case 'f': expect("false"); return new JsonNode(JsonNode.BOOL, null, null, null, 0, false);
                case 'n': expect("null"); return new JsonNode(JsonNode.NULL, null, null, null, 0, false);
                default:
                    if (c == '-' || (c >= '0' && c <= '9')) return parseNumber();
                    throw new SlotsyncException.AiServiceException("Unexpected character in JSON: '" + c + "'");
            }
        }

        private void expect(String word) throws SlotsyncException.AiServiceException {
            if (!s.startsWith(word, pos)) {
                throw new SlotsyncException.AiServiceException("Invalid JSON literal at offset " + pos);
            }
            pos += word.length();
        }

        private JsonNode parseObject() throws SlotsyncException.AiServiceException {
            pos++; // {
            // collect into parallel growing plain arrays
            String[] keys = new String[8];
            JsonNode[] vals = new JsonNode[8];
            int n = 0;
            skipWs();
            if (!done() && s.charAt(pos) == '}') { pos++; return new JsonNode(JsonNode.OBJECT, shrink(keys, n), shrinkNodes(vals, n), null, 0, false); }
            while (true) {
                skipWs();
                if (done() || s.charAt(pos) != '"') throw new SlotsyncException.AiServiceException("Expected object key");
                String key = parseString();
                skipWs();
                if (done() || s.charAt(pos) != ':') throw new SlotsyncException.AiServiceException("Expected ':' after key");
                pos++;
                skipWs();
                JsonNode val = parseValue();
                if (n == keys.length) {
                    keys = grow(keys, n);
                    vals = growNodes(vals, n);
                }
                keys[n] = key;
                vals[n] = val;
                n++;
                skipWs();
                if (done()) throw new SlotsyncException.AiServiceException("Unterminated object");
                if (s.charAt(pos) == ',') { pos++; continue; }
                if (s.charAt(pos) == '}') { pos++; return new JsonNode(JsonNode.OBJECT, shrink(keys, n), shrinkNodes(vals, n), null, 0, false); }
                throw new SlotsyncException.AiServiceException("Expected ',' or '}' in object");
            }
        }

        private JsonNode parseArray() throws SlotsyncException.AiServiceException {
            pos++; // [
            JsonNode[] vals = new JsonNode[8];
            int n = 0;
            skipWs();
            if (!done() && s.charAt(pos) == ']') { pos++; return new JsonNode(JsonNode.ARRAY, null, new JsonNode[0], null, 0, false); }
            while (true) {
                skipWs();
                JsonNode val = parseValue();
                if (n == vals.length) vals = growNodes(vals, n);
                vals[n++] = val;
                skipWs();
                if (done()) throw new SlotsyncException.AiServiceException("Unterminated array");
                if (s.charAt(pos) == ',') { pos++; continue; }
                if (s.charAt(pos) == ']') { pos++; return new JsonNode(JsonNode.ARRAY, null, shrinkNodes(vals, n), null, 0, false); }
                throw new SlotsyncException.AiServiceException("Expected ',' or ']' in array");
            }
        }

        private String parseString() throws SlotsyncException.AiServiceException {
            pos++; // opening quote
            StringBuilder sb = new StringBuilder();
            while (!done()) {
                char c = s.charAt(pos++);
                if (c == '"') return sb.toString();
                if (c == '\\') {
                    if (done()) throw new SlotsyncException.AiServiceException("Unterminated escape");
                    char e = s.charAt(pos++);
                    switch (e) {
                        case '"': sb.append('"'); break;
                        case '\\': sb.append('\\'); break;
                        case '/': sb.append('/'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'n': sb.append('\n'); break;
                        case 'r': sb.append('\r'); break;
                        case 't': sb.append('\t'); break;
                        case 'u':
                            if (pos + 4 > s.length()) throw new SlotsyncException.AiServiceException("Bad unicode escape");
                            sb.append((char) Integer.parseInt(s.substring(pos, pos + 4), 16));
                            pos += 4;
                            break;
                        default: throw new SlotsyncException.AiServiceException("Unknown escape: \\" + e);
                    }
                } else {
                    sb.append(c);
                }
            }
            throw new SlotsyncException.AiServiceException("Unterminated string");
        }

        private JsonNode parseNumber() throws SlotsyncException.AiServiceException {
            int start = pos;
            while (!done()) {
                char c = s.charAt(pos);
                if ((c >= '0' && c <= '9') || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') pos++;
                else break;
            }
            try {
                return new JsonNode(JsonNode.NUMBER, null, null, null, Double.parseDouble(s.substring(start, pos)), false);
            } catch (NumberFormatException e) {
                throw new SlotsyncException.AiServiceException("Invalid number: " + s.substring(start, pos));
            }
        }

        private static String[] grow(String[] arr, int n) {
            String[] bigger = new String[arr.length * 2];
            for (int i = 0; i < n; i++) bigger[i] = arr[i];
            return bigger;
        }

        private static JsonNode[] growNodes(JsonNode[] arr, int n) {
            JsonNode[] bigger = new JsonNode[arr.length * 2];
            for (int i = 0; i < n; i++) bigger[i] = arr[i];
            return bigger;
        }

        private static String[] shrink(String[] arr, int n) {
            String[] exact = new String[n];
            for (int i = 0; i < n; i++) exact[i] = arr[i];
            return exact;
        }

        private static JsonNode[] shrinkNodes(JsonNode[] arr, int n) {
            JsonNode[] exact = new JsonNode[n];
            for (int i = 0; i < n; i++) exact[i] = arr[i];
            return exact;
        }
    }

    // ================= WRITING =================

    /** Small mutable string-builder JSON writer helper. */
    public static String str(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        return sb.append('"').toString();
    }

    /** Removes markdown fences / prose around a JSON value returned by an LLM. */
    public static String extractJsonSpan(String text) {
        String t = text.trim();
        if (t.startsWith("```")) {
            int firstNl = t.indexOf('\n');
            if (firstNl >= 0) t = t.substring(firstNl + 1);
            int fence = t.lastIndexOf("```");
            if (fence >= 0) t = t.substring(0, fence);
        }
        int objStart = t.indexOf('{');
        int arrStart = t.indexOf('[');
        int start;
        char open, close;
        if (objStart >= 0 && (arrStart < 0 || objStart < arrStart)) { start = objStart; open = '{'; close = '}'; }
        else if (arrStart >= 0) { start = arrStart; open = '['; close = ']'; }
        else return t;
        int depth = 0;
        boolean inString = false;
        for (int i = start; i < t.length(); i++) {
            char c = t.charAt(i);
            if (inString) {
                if (c == '\\') i++;
                else if (c == '"') inString = false;
            } else if (c == '"') {
                inString = true;
            } else if (c == open) {
                depth++;
            } else if (c == close) {
                depth--;
                if (depth == 0) return t.substring(start, i + 1);
            }
        }
        return t;
    }
}
