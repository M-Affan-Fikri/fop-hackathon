package slotsync;

/**
 * Base class for all custom exceptions in SlotSync UM.
 * Rule: custom exception classes designed for invalid situations, thrown and caught correctly.
 */
public class SlotsyncException extends Exception {

    private final int httpStatus; // suggested HTTP status for the API layer

    public SlotsyncException(String message, int httpStatus) {
        super(message);
        this.httpStatus = httpStatus;
    }

    public SlotsyncException(String message, int httpStatus, Throwable cause) {
        super(message, cause);
        this.httpStatus = httpStatus;
    }

    public int getHttpStatus() {
        return httpStatus;
    }

    // ---- Concrete custom exceptions ----

    /** 400 - malformed request, bad parameters, unsupported image. */
    public static class BadRequestException extends SlotsyncException {
        public BadRequestException(String message) { super(message, 400); }
    }

    /** 404 - group / meeting / member not found. */
    public static class NotFoundException extends SlotsyncException {
        public NotFoundException(String message) { super(message, 404); }
    }

    /** 422 - business rule violated (e.g. invalid day, empty venue catalog). */
    public static class BusinessRuleException extends SlotsyncException {
        public BusinessRuleException(String message) { super(message, 422); }
    }

    /** 502 - ILMU AI service failed or returned unparseable output. */
    public static class AiServiceException extends SlotsyncException {
        public AiServiceException(String message) { super(message, 502); }
        public AiServiceException(String message, Throwable cause) { super(message, 502, cause); }
    }

    /** 500 - persistence / file I/O failure. */
    public static class StorageException extends SlotsyncException {
        public StorageException(String message) { super(message, 500); }
        public StorageException(String message, Throwable cause) { super(message, 500, cause); }
    }
}
