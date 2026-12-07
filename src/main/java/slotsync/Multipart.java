package slotsync;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Minimal multipart/form-data parser (JDK-only, no collections).
 * Fields are stored in parallel plain arrays with a counter.
 */
final class Multipart {

    private String[] fieldNames = new String[8];
    private String[] fieldValues = new String[8];
    private int fieldCount = 0;

    private String[] fileNames = new String[4];
    private String[] fileContentTypes = new String[4];
    private byte[][] fileContents = new byte[4][];
    private int fileCount = 0;

    private Multipart() {}

    static Multipart parse(String contentType, byte[] body) throws SlotsyncException.BadRequestException {
        String boundary = extractBoundary(contentType);
        if (boundary == null) {
            throw new SlotsyncException.BadRequestException("Missing multipart boundary");
        }

        Multipart mp = new Multipart();
        String bodyStr = new String(body, StandardCharsets.ISO_8859_1); // binary-safe framing
        String delimiter = "--" + boundary;

        int pos = bodyStr.indexOf(delimiter);
        while (pos >= 0) {
            int partStart = pos + delimiter.length();
            if (partStart + 1 < bodyStr.length() && bodyStr.startsWith("--", partStart)) break; // final boundary
            // skip CRLF after boundary
            if (bodyStr.startsWith("\r\n", partStart)) partStart += 2;
            int headerEnd = bodyStr.indexOf("\r\n\r\n", partStart);
            if (headerEnd < 0) break;
            String headers = bodyStr.substring(partStart, headerEnd);
            int contentStart = headerEnd + 4;
            int nextBoundary = bodyStr.indexOf(delimiter, contentStart);
            if (nextBoundary < 0) break;
            int contentEnd = nextBoundary - 2; // strip trailing CRLF
            if (contentEnd < contentStart) contentEnd = contentStart;
            byte[] content = new byte[contentEnd - contentStart];
            System.arraycopy(body, contentStart, content, 0, content.length);

            mp.consumePart(headers, content);
            pos = nextBoundary;
        }
        return mp;
    }

    private static String extractBoundary(String contentType) throws SlotsyncException.BadRequestException {
        String[] segments = contentType.split(";");
        for (int i = 0; i < segments.length; i++) {
            String seg = segments[i].trim();
            if (seg.toLowerCase().startsWith("boundary=")) {
                String b = seg.substring("boundary=".length());
                if (b.startsWith("\"") && b.endsWith("\"") && b.length() >= 2) {
                    b = b.substring(1, b.length() - 1);
                }
                return b;
            }
        }
        throw new SlotsyncException.BadRequestException("multipart/form-data boundary not found");
    }

    private void consumePart(String headers, byte[] content) {
        String name = null;
        boolean isFile = false;
        String fileContentType = null;

        String[] headerLines = headers.split("\r\n");
        for (int i = 0; i < headerLines.length; i++) {
            String line = headerLines[i];
            if (line.toLowerCase().startsWith("content-disposition:")) {
                name = extractQuotedParam(line, "name");
                isFile = line.toLowerCase().contains("filename=");
            }
            if (line.toLowerCase().startsWith("content-type:")) {
                fileContentType = line.substring("content-type:".length()).trim();
            }
        }
        if (name == null) return;

        if (isFile) {
            if (fileCount == fileContents.length) growFiles();
            fileNames[fileCount] = name;
            fileContentTypes[fileCount] = fileContentType;
            fileContents[fileCount] = content;
            fileCount++;
        } else {
            if (fieldCount == fieldNames.length) growFields();
            fieldNames[fieldCount] = name;
            fieldValues[fieldCount] = new String(content, StandardCharsets.UTF_8);
            fieldCount++;
        }
    }

    private static String extractQuotedParam(String line, String param) {
        String lower = line.toLowerCase();
        int idx = lower.indexOf(param + "=");
        if (idx < 0) return null;
        int start = line.indexOf('"', idx);
        if (start < 0) {
            String rest = line.substring(idx + param.length() + 1);
            int end = rest.indexOf(';');
            return end < 0 ? rest.trim() : rest.substring(0, end).trim();
        }
        int end = line.indexOf('"', start + 1);
        if (end < 0) return null;
        return line.substring(start + 1, end);
    }

    String field(String name) {
        for (int i = 0; i < fieldCount; i++) {
            if (fieldNames[i].equals(name)) return fieldValues[i];
        }
        return null;
    }

    byte[] file(String name) {
        for (int i = 0; i < fileCount; i++) {
            if (fileNames[i].equals(name)) return fileContents[i];
        }
        return null;
    }

    String fileContentType(String name) {
        for (int i = 0; i < fileCount; i++) {
            if (fileNames[i].equals(name)) return fileContentTypes[i];
        }
        return null;
    }

    // Growth helpers (plain arrays only)

    private void growFields() {
        String[] names = new String[fieldNames.length * 2];
        String[] values = new String[fieldValues.length * 2];
        for (int i = 0; i < fieldCount; i++) {
            names[i] = fieldNames[i];
            values[i] = fieldValues[i];
        }
        fieldNames = names;
        fieldValues = values;
    }

    private void growFiles() {
        String[] names = new String[fileNames.length * 2];
        String[] types = new String[fileContentTypes.length * 2];
        byte[][] contents = new byte[fileContents.length * 2][];
        for (int i = 0; i < fileCount; i++) {
            names[i] = fileNames[i];
            types[i] = fileContentTypes[i];
            contents[i] = fileContents[i];
        }
        fileNames = names;
        fileContentTypes = types;
        fileContents = contents;
    }
}
