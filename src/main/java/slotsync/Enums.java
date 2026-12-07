package slotsync;

/**
 * Weekday and activity enumerations (no java.util usage).
 */
public final class Enums {

    private Enums() {}

    public enum DayOfWeek {
        MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY, SUNDAY;

        public java.time.DayOfWeek toJavaDay() {
            return java.time.DayOfWeek.valueOf(name());
        }

        public static DayOfWeek parse(String raw) throws SlotsyncException.BadRequestException {
            if (raw == null) throw new SlotsyncException.BadRequestException("dayOfWeek is required");
            try {
                return DayOfWeek.valueOf(raw.trim().toUpperCase());
            } catch (IllegalArgumentException e) {
                throw new SlotsyncException.BadRequestException("Unknown dayOfWeek: " + raw);
            }
        }
    }

    public enum ActivityType {
        LECTURE, TUTORIAL, LAB, SEMINAR, OTHER;

        public static ActivityType parse(String raw) {
            if (raw == null || raw.isBlank()) return OTHER;
            String t = raw.trim().toUpperCase();
            for (ActivityType a : values()) {
                if (t.startsWith(a.name()) || t.contains(a.name())) return a;
            }
            return OTHER;
        }
    }
}
