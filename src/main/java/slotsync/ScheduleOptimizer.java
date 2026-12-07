package slotsync;

/**
 * Feature B: heatmap aggregation + free-window scanning + UM venue proximity scoring.
 * All intermediate result sets are plain arrays with counters.
 */
public class ScheduleOptimizer {

    public static final int DAY_START_MIN = 8 * 60;   // 08:00
    public static final int DAY_END_MIN = 22 * 60;    // 22:00
    private static final int SLOT_STEP_MIN = 30;
    private static final int COMING_FROM_CLASS_MAX_GAP_MIN = 90;
    private static final int MAX_RECOMMENDATIONS = 10;

    private final CampusVenueCatalog catalog;

    public ScheduleOptimizer(CampusVenueCatalog catalog) {
        this.catalog = catalog;
    }

    // ---- result holders (plain arrays) ----

    public static final class HourSlot {
        public final String start;
        public final String end;
        public final int conflictCount;
        public final String[] freeMembers;
        public final String[] busyMembers;

        HourSlot(String start, String end, int conflictCount, String[] freeMembers, String[] busyMembers) {
            this.start = start;
            this.end = end;
            this.conflictCount = conflictCount;
            this.freeMembers = freeMembers;
            this.busyMembers = busyMembers;
        }
    }

    public static final class DayHeatmap {
        public final String day;
        public final HourSlot[] hours;

        DayHeatmap(String day, HourSlot[] hours) {
            this.day = day;
            this.hours = hours;
        }
    }

    public static final class VenueRecommendation {
        public final String venueName;
        public final String zone;
        public final String spaceDescription;
        public final double distanceScore;
        public final String justification;

        VenueRecommendation(String venueName, String zone, String spaceDescription,
                            double distanceScore, String justification) {
            this.venueName = venueName;
            this.zone = zone;
            this.spaceDescription = spaceDescription;
            this.distanceScore = distanceScore;
            this.justification = justification;
        }
    }

    public static final class Recommendation {
        public final String day;
        public final String startTime;
        public final String endTime;
        public final int durationMinutes;
        public final int attendanceCount;
        public final int attendancePercent;
        public final String[] availableMembers;
        public final String[] membersComingFromClass;
        public final String[] originVenues;
        public final VenueRecommendation[] venues;

        Recommendation(String day, String startTime, String endTime, int durationMinutes,
                       int attendanceCount, int attendancePercent, String[] availableMembers,
                       String[] membersComingFromClass, String[] originVenues,
                       VenueRecommendation[] venues) {
            this.day = day;
            this.startTime = startTime;
            this.endTime = endTime;
            this.durationMinutes = durationMinutes;
            this.attendanceCount = attendanceCount;
            this.attendancePercent = attendancePercent;
            this.availableMembers = availableMembers;
            this.membersComingFromClass = membersComingFromClass;
            this.originVenues = originVenues;
            this.venues = venues;
        }
    }

    // ---- Feature A heatmap ----

    public DayHeatmap[] buildHeatmap(StudyGroup group) {
        GroupMember[] members = group.getMembers();
        int memberCount = group.getMemberCount();
        String[] memberNames = new String[memberCount];
        String[] memberIds = new String[memberCount];
        for (int i = 0; i < memberCount; i++) {
            memberNames[i] = members[i].getMemberName();
            memberIds[i] = members[i].getId();
        }

        Enums.DayOfWeek[] days = Enums.DayOfWeek.values();
        DayHeatmap[] heatmaps = new DayHeatmap[days.length];
        for (int d = 0; d < days.length; d++) {
            BusySlot[] daySlots = group.busySlotsOnDay(days[d]);
            HourSlot[] hours = new HourSlot[14]; // 08:00 to 22:00
            for (int h = 0; h < 14; h++) {
                int from = DAY_START_MIN + h * 60;
                int to = from + 60;

                String[] busyArr = new String[memberCount];
                int busyN = 0;
                String[] freeArr = new String[memberCount];
                int freeN = 0;
                for (int m = 0; m < memberCount; m++) {
                    if (anyOverlap(daySlots, memberIds[m], from, to)) {
                        busyArr[busyN++] = memberNames[m];
                    } else {
                        freeArr[freeN++] = memberNames[m];
                    }
                }
                hours[h] = new HourSlot(minutesToTime(from), minutesToTime(to),
                        busyN, shrink(freeArr, freeN), shrink(busyArr, busyN));
            }
            heatmaps[d] = new DayHeatmap(days[d].name(), hours);
        }
        return heatmaps;
    }

    private boolean anyOverlap(BusySlot[] daySlots, String memberId, int from, int to) {
        for (int i = 0; i < daySlots.length; i++) {
            if (daySlots[i].getMemberId().equals(memberId) && daySlots[i].overlaps(from, to)) {
                return true;
            }
        }
        return false;
    }

    // ---- Feature B recommendations ----

    public Recommendation[] findRecommendations(Database db, StudyGroup group,
                                                int durationMinutes, String[] preferredDays,
                                                int minAttendancePercent)
            throws SlotsyncException.BusinessRuleException {
        if (durationMinutes < 30 || durationMinutes > 120) {
            throw new SlotsyncException.BusinessRuleException("durationMinutes must be between 30 and 120");
        }
        if (minAttendancePercent < 0 || minAttendancePercent > 100) {
            throw new SlotsyncException.BusinessRuleException("minAttendancePercent must be between 0 and 100");
        }
        if (group.getMemberCount() == 0) {
            throw new SlotsyncException.BusinessRuleException(
                    "Group has no members yet - upload at least one timetable first");
        }
        CampusVenue[] allVenues = catalog.all();
        if (allVenues.length == 0) {
            throw new SlotsyncException.BusinessRuleException("Campus venue catalog is empty");
        }

        Enums.DayOfWeek[] days = filterDays(preferredDays);
        Recommendation[] candidates = new Recommendation[days.length * 28]; // 28 windows/day max
        int candidateCount = 0;

        for (int d = 0; d < days.length; d++) {
            Enums.DayOfWeek day = days[d];
            BusySlot[] daySlots = group.busySlotsOnDay(day);

            for (int offset = 0; offset + durationMinutes <= 14 * 60; offset += SLOT_STEP_MIN) {
                int from = DAY_START_MIN + offset;
                int to = from + durationMinutes;

                String[] availableIds = new String[group.getMemberCount()];
                String[] availableNames = new String[group.getMemberCount()];
                int availableN = 0;

                GroupMember[] members = group.getMembers();
                for (int m = 0; m < group.getMemberCount(); m++) {
                    if (!anyOverlap(daySlots, members[m].getId(), from, to)) {
                        availableIds[availableN] = members[m].getId();
                        availableNames[availableN] = members[m].getMemberName();
                        availableN++;
                    }
                }
                if (availableN == 0) continue;

                int percent = Math.round(availableN * 100f / group.getMemberCount());
                if (percent < minAttendancePercent) continue;

                // Who is coming from a preceding class, and from where?
                String[] comingNames = new String[availableN];
                int comingN = 0;
                String[] originRaw = new String[availableN];
                int originN = 0;
                for (int m = 0; m < availableN; m++) {
                    BusySlot prev = latestClassEndingBefore(daySlots, availableIds[m], from);
                    if (prev != null) {
                        comingNames[comingN++] = availableNames[m];
                        if (prev.getVenue() != null && !"UNKNOWN".equalsIgnoreCase(prev.getVenue())) {
                            originRaw[originN++] = prev.getVenue();
                        }
                    }
                }

                // sized by member count: the ONLINE fallback below may add more
                // origins than the raw list resolved (e.g. all-ONLINE classes)
                CampusVenue[] origins = new CampusVenue[group.getMemberCount()];
                int originsN = 0;
                for (int i = 0; i < originN; i++) {
                    CampusVenue resolved = catalog.resolveVenueName(originRaw[i]);
                    if (resolved != null && !alreadyContains(origins, originsN, resolved)) {
                        origins[originsN++] = resolved;
                    }
                }

                // Members whose latest class was ONLINE have no physical origin venue.
                // Fall back to the physical venues they attended earlier that day so a
                // real distance can still be measured instead of showing n/a.
                if (originsN == 0) {
                    CampusVenue[] extra = new CampusVenue[group.getMemberCount()];
                    int extraN = 0;
                    for (int m = 0; m < availableN; m++) {
                        BusySlot[] memberSlots = slotsOfMemberToday(daySlots, availableIds[m]);
                        // walk backwards: latest physical class venue of that member
                        for (int s = memberSlots.length - 1; s >= 0; s--) {
                            CampusVenue resolved = catalog.resolveVenueName(memberSlots[s].getVenue());
                            if (resolved != null && !alreadyContains(extra, extraN, resolved)) {
                                extra[extraN++] = resolved;
                                break; // one origin per member is enough
                            }
                        }
                    }
                    for (int i = 0; i < extraN; i++) origins[i] = extra[i];
                    originsN = extraN;
                }

                VenueRecommendation[] venues = rankVenues(origins, originsN, allVenues, availableN);

                candidates[candidateCount++] = new Recommendation(day.name(),
                        minutesToTime(from), minutesToTime(to), durationMinutes,
                        availableN, percent,
                        shrink(availableNames, availableN), shrink(comingNames, comingN),
                        shrink(originRaw, originN), venues);
            }
        }

        Recommendation[] compact = shrinkRecs(candidates, candidateCount);
        sortRecommendations(compact);
        return collapseRuns(compact);
    }

    private Enums.DayOfWeek[] filterDays(String[] preferredDays) throws SlotsyncException.BusinessRuleException {
        if (preferredDays == null || preferredDays.length == 0) {
            return Enums.DayOfWeek.values();
        }
        Enums.DayOfWeek[] result = new Enums.DayOfWeek[preferredDays.length];
        int n = 0;
        for (int i = 0; i < preferredDays.length; i++) {
            try {
                result[n++] = Enums.DayOfWeek.valueOf(preferredDays[i].trim().toUpperCase());
            } catch (IllegalArgumentException e) {
                throw new SlotsyncException.BusinessRuleException("Unknown preferredDay: " + preferredDays[i]);
            }
        }
        return result;
    }

    private BusySlot latestClassEndingBefore(BusySlot[] daySlots, String memberId, int windowStart) {
        BusySlot best = null;
        for (int i = 0; i < daySlots.length; i++) {
            BusySlot s = daySlots[i];
            if (s.getMemberId().equals(memberId) && s.endsJustBefore(windowStart, COMING_FROM_CLASS_MAX_GAP_MIN)) {
                if (best == null || s.getEndMinutes() > best.getEndMinutes()) best = s;
            }
        }
        return best;
    }

    /** Returns one member's slots for the day, chronological by end time (new array). */
    private BusySlot[] slotsOfMemberToday(BusySlot[] daySlots, String memberId) {
        BusySlot[] tmp = new BusySlot[daySlots.length];
        int n = 0;
        for (int i = 0; i < daySlots.length; i++) {
            if (daySlots[i].getMemberId().equals(memberId)) tmp[n++] = daySlots[i];
        }
        // insertion sort by end time (plain arrays, course-rule compliant)
        for (int i = 1; i < n; i++) {
            BusySlot key = tmp[i];
            int j = i - 1;
            while (j >= 0 && tmp[j].getEndMinutes() > key.getEndMinutes()) {
                tmp[j + 1] = tmp[j];
                j--;
            }
            tmp[j + 1] = key;
        }
        BusySlot[] result = new BusySlot[n];
        for (int i = 0; i < n; i++) result[i] = tmp[i];
        return result;
    }

    private static boolean alreadyContains(CampusVenue[] arr, int n, CampusVenue v) {
        for (int i = 0; i < n; i++) {
            if (arr[i] == v) return true;
        }
        return false;
    }

    /**
     * Ranks venues: average walking distance from members' previous classes
     * (polymorphic describeSpace/groupSuitabilityPenalty used here) + capacity check.
     * When no origin venue resolves, distance is reported as -1 (unknown) so the
     * ranking falls back to suitability only and the UI shows no fake km value.
     */
    private VenueRecommendation[] rankVenues(CampusVenue[] origins, int originsN,
                                             CampusVenue[] allVenues, int groupSize) {
        VenueRecommendation[] recs = new VenueRecommendation[allVenues.length];
        for (int i = 0; i < allVenues.length; i++) {
            CampusVenue v = allVenues[i];
            double distance;
            boolean hasRealDistance = originsN > 0;
            if (!hasRealDistance) {
                distance = -1.0; // unknown, not a real measurement
            } else {
                double sum = 0;
                for (int o = 0; o < originsN; o++) sum += origins[o].distanceKmTo(v);
                distance = sum / originsN;
            }
            // ranking still needs a comparable number: distance when known,
            // otherwise 0 for all so suitability alone decides the order
            double rankDistance = hasRealDistance ? distance : 0.0;
            double score = rankDistance + v.groupSuitabilityPenalty() + (v.canSeat(groupSize) ? 0 : 0.5);

            String justification;
            if (!hasRealDistance) {
                justification = "Central, well-known UM location (no nearby class to measure from). " + v.describeSpace();
            } else {
                justification = String.format("Approx. %.1f km from most members' previous classes. %s (seats %d)",
                        distance, v.describeSpace(), v.getCapacity());
            }
            recs[i] = new VenueRecommendation(v.getName(), v.getZone(), v.describeSpace(),
                    hasRealDistance ? Math.round(distance * 100.0) / 100.0 : -1.0, justification);
        }
        sortByScore(recs);

        VenueRecommendation[] top = new VenueRecommendation[Math.min(5, recs.length)];
        for (int i = 0; i < top.length; i++) top[i] = recs[i];
        return top;
    }

    private static void sortByScore(VenueRecommendation[] recs) {
        // simple insertion sort (allowed: not a java.util collection)
        for (int i = 1; i < recs.length; i++) {
            VenueRecommendation key = recs[i];
            int j = i - 1;
            while (j >= 0 && recs[j].distanceScore > key.distanceScore) {
                recs[j + 1] = recs[j];
                j--;
            }
            recs[j + 1] = key;
        }
    }

    private static void sortRecommendations(Recommendation[] recs) {
        for (int i = 1; i < recs.length; i++) {
            Recommendation key = recs[i];
            int j = i - 1;
            while (j >= 0 && better(key, recs[j])) {
                recs[j + 1] = recs[j];
                j--;
            }
            recs[j + 1] = key;
        }
    }

    private static boolean better(Recommendation a, Recommendation b) {
        if (a.attendancePercent != b.attendancePercent) return a.attendancePercent > b.attendancePercent;
        double sa = a.venues.length > 0 ? a.venues[0].distanceScore : Double.MAX_VALUE;
        double sb = b.venues.length > 0 ? b.venues[0].distanceScore : Double.MAX_VALUE;
        return sa < sb;
    }

    /** Keeps only the earliest window of each run of adjacent same-attendance windows. */
    private static Recommendation[] collapseRuns(Recommendation[] windows) {
        Recommendation[] tmp = new Recommendation[windows.length];
        int n = 0;
        Recommendation prev = null;
        for (int i = 0; i < windows.length; i++) {
            Recommendation cur = windows[i];
            boolean isContinuation = prev != null
                    && cur.attendancePercent == prev.attendancePercent
                    && prev.endTime.equals(cur.startTime);
            if (!isContinuation) tmp[n++] = cur;
            prev = cur;
        }
        Recommendation[] limited = new Recommendation[Math.min(MAX_RECOMMENDATIONS, n)];
        for (int i = 0; i < limited.length; i++) limited[i] = tmp[i];
        return limited;
    }

    // ---- shared helpers ----

    static String minutesToTime(int minutes) {
        return String.format("%02d:%02d", minutes / 60, minutes % 60);
    }

    static int timeToMinutes(String hhmm) throws SlotsyncException.BadRequestException {
        if (hhmm == null || hhmm.isBlank()) throw new SlotsyncException.BadRequestException("Time is required (HH:mm)");
        int colon = hhmm.indexOf(':');
        if (colon < 0) throw new SlotsyncException.BadRequestException("Invalid time format, expected HH:mm: " + hhmm);
        try {
            int h = Integer.parseInt(hhmm.substring(0, colon).trim());
            int m = Integer.parseInt(hhmm.substring(colon + 1).trim());
            if (h < 0 || h > 23 || m < 0 || m > 59) throw new NumberFormatException();
            return h * 60 + m;
        } catch (NumberFormatException e) {
            throw new SlotsyncException.BadRequestException("Invalid time format, expected HH:mm: " + hhmm);
        }
    }

    static String[] shrink(String[] arr, int n) {
        String[] exact = new String[n];
        for (int i = 0; i < n; i++) exact[i] = arr[i];
        return exact;
    }

    private static Recommendation[] shrinkRecs(Recommendation[] arr, int n) {
        Recommendation[] exact = new Recommendation[n];
        for (int i = 0; i < n; i++) exact[i] = arr[i];
        return exact;
    }
}
