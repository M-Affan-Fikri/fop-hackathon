package slotsync;

/**
 * Catalog of UM campus venues. Plain array + counter, polymorphic lookups.
 */
public class CampusVenueCatalog {

    private CampusVenue[] venues = new CampusVenue[40];
    private int venueCount = 0;

    public CampusVenueCatalog() {
        seed();
    }

    private void seed() {
        add(new ComputerLab("ven-lab1", "FSKTM Computer Lab 1", "FSKTM", "Building A, FSKTM", -3.12780, 101.72790, 40, 40));
        add(new ComputerLab("ven-lab2", "FSKTM Computer Lab 2", "FSKTM", "Building A, FSKTM", -3.12760, 101.72810, 35, 35));
        add(new DiscussionRoom("ven-fsktm-disc", "FSKTM Discussion Room", "FSKTM", "Level 2, FSKTM", -3.12790, 101.72820, 20, 2));
        add(new DiscussionRoom("ven-lib-disc1", "Perpustakaan Utama Discussion Room 1", "CENTRAL_LIBRARY", "Level 1, Perpustakaan Utama", -3.12590, 101.73060, 12, 1));
        add(new DiscussionRoom("ven-lib-disc2", "Perpustakaan Utama Discussion Room 2", "CENTRAL_LIBRARY", "Level 1, Perpustakaan Utama", -3.12590, 101.73060, 12, 1));
        add(new QuietStudyArea("ven-lib-read", "Perpustakaan Utama Reading Hall", "CENTRAL_LIBRARY", "Level 2, Perpustakaan Utama", -3.12590, 101.73060, 100));
        add(new StudyLounge("ven-kk1", "KK1 Study Lounge", "RESIDENTIAL_COLLEGE", "KK1 common area", -3.12100, 101.73500, 15, "Kolej Kediaman 1"));
        add(new StudyLounge("ven-kk2", "KK2 Study Lounge", "RESIDENTIAL_COLLEGE", "KK2 common area", -3.12050, 101.73560, 15, "Kolej Kediaman 2"));
        add(new StudyLounge("ven-kk3", "KK3 Study Lounge", "RESIDENTIAL_COLLEGE", "KK3 common area", -3.11980, 101.73620, 15, "Kolej Kediaman 3"));
        add(new StudyLounge("ven-kk4", "KK4 Study Lounge", "RESIDENTIAL_COLLEGE", "KK4 common area", -3.11920, 101.73680, 15, "Kolej Kediaman 4"));
        add(new StudyLounge("ven-kk5", "KK5 Study Lounge", "RESIDENTIAL_COLLEGE", "KK5 common area", -3.11860, 101.73740, 15, "Kolej Kediaman 5"));
        add(new StudyLounge("ven-kk6", "KK6 Study Lounge", "RESIDENTIAL_COLLEGE", "KK6 common area", -3.11800, 101.73800, 15, "Kolej Kediaman 6"));
        add(new StudyLounge("ven-kk7", "KK7 Study Lounge", "RESIDENTIAL_COLLEGE", "KK7 common area", -3.11740, 101.73860, 15, "Kolej Kediaman 7"));
        add(new StudyLounge("ven-kk8", "KK8 Study Lounge", "RESIDENTIAL_COLLEGE", "KK8 common area", -3.11680, 101.73920, 15, "Kolej Kediaman 8"));
        add(new StudyLounge("ven-kk9", "KK9 Study Lounge", "RESIDENTIAL_COLLEGE", "KK9 common area", -3.11620, 101.73980, 15, "Kolej Kediaman 9"));
        add(new StudyLounge("ven-kk10", "KK10 Study Lounge", "RESIDENTIAL_COLLEGE", "KK10 common area", -3.11560, 101.74040, 15, "Kolej Kediaman 10"));
        add(new StudyLounge("ven-kk11", "KK11 Study Lounge", "RESIDENTIAL_COLLEGE", "KK11 common area", -3.11500, 101.74100, 15, "Kolej Kediaman 11"));
        add(new StudyLounge("ven-kk12", "KK12 Study Lounge", "RESIDENTIAL_COLLEGE", "KK12 common area", -3.11440, 101.74160, 15, "Kolej Kediaman 12"));
        add(new StudyLounge("ven-kk13", "KK13 Study Lounge", "RESIDENTIAL_COLLEGE", "KK13 common area", -3.11380, 101.74220, 15, "Kolej Kediaman 13"));
        add(new CafeteriaVenue("ven-eng-caf", "Faculty of Engineering Cafeteria", "ENGINEERING", "Faculty of Engineering", -3.13500, 101.73300, 60));
        add(new DiscussionRoom("ven-eng-foyer", "Engineering Block F Foyer", "ENGINEERING", "Faculty of Engineering", -3.13480, 101.73260, 30, 0));
        add(new DiscussionRoom("ven-sci-disc", "Faculty of Science Block A Discussion Area", "SCIENCE", "Faculty of Science", -3.13100, 101.73400, 25, 1));
        add(new CafeteriaVenue("ven-kps-food", "KPS (Kompleks Perdanasiswa) Food Court Corner", "PERDANASISWA", "Perdanasiswa Complex", -3.12300, 101.73200, 80));
        add(new DiscussionRoom("ven-kps-pods", "KPS Student Discussion Pods", "PERDANASISWA", "Level 2, Perdanasiswa Complex", -3.12310, 101.73210, 16, 1));
    }

    private void add(CampusVenue v) {
        if (venueCount == venues.length) {
            CampusVenue[] bigger = new CampusVenue[venues.length * 2];
            for (int i = 0; i < venueCount; i++) bigger[i] = venues[i];
            venues = bigger;
        }
        venues[venueCount++] = v;
    }

    public CampusVenue[] all() {
        CampusVenue[] copy = new CampusVenue[venueCount];
        for (int i = 0; i < venueCount; i++) copy[i] = venues[i];
        return copy;
    }

    public int count() {
        return venueCount;
    }

    /**
     * Resolves a free-text class venue (e.g. "DK1 FSKTM", "Kolej Kediaman 12",
     * "Makmal Komputer 2") to the closest matching catalog entry, or null.
     */
    public CampusVenue resolveVenueName(String rawVenue) {
        if (rawVenue == null || rawVenue.isBlank() || "UNKNOWN".equalsIgnoreCase(rawVenue)) return null;
        String lower = rawVenue.toLowerCase();

        // KK pattern first ("Kolej Kediaman 12" / "KK12")
        String digits = "";
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if (c >= '0' && c <= '9') digits += c;
        }
        if ((lower.contains("kk") || lower.contains("kolej") || lower.contains("kediaman")) && !digits.isEmpty()) {
            CampusVenue kk = findByNameContains("kk" + digits);
            if (kk != null) return kk;
        }
        if (lower.contains("makmal") || lower.contains("computer lab") || lower.contains("komputer")) {
            CampusVenue lab = findByNameContains("computer lab");
            if (lab != null) return lab;
        }
        if (lower.contains("perpustakaan") || lower.contains("library")) {
            CampusVenue lib = findByNameContains("discussion room 1");
            if (lib != null) return lib;
        }
        // DK1/DK2/DK3 are FSKTM lecture halls (dewan kuliah)
        if (lower.contains("dk1") || lower.contains("dk2") || lower.contains("dk3")
                || lower.contains("fsktm")) return findByNameContains("fsktm");
        // MM1/MM2/MM3 are FSKTM multimedia/micro labs; MPH is FSKTM main hall
        if (lower.contains("mm1") || lower.contains("mm2") || lower.contains("mm3")
                || lower.contains("mph") || lower.contains("mikro")) return findByNameContains("fsktm");
        // ML/BK/Makmal are campus computer/bahasa labs - treat as FSKTM labs too
        if (lower.equals("ml") || lower.contains("makmal") || lower.startsWith("bk")
                || lower.contains("bilik kuliah")) return findByNameContains("computer lab");
        if (lower.contains("perdanasiswa") || lower.contains("kps")) return findByNameContains("kps");
        if (lower.contains("engineering") || lower.contains("kejuruteraan")) return findByNameContains("engineering");
        if (lower.contains("sains") || lower.contains("science")) return findByNameContains("science");

        // Fallback: token containment match
        CampusVenue best = null;
        double bestScore = 0;
        CampusVenue[] all = all();
        for (int i = 0; i < all.length; i++) {
            CampusVenue v = all[i];
            double score = tokenOverlap(lower, v.getName().toLowerCase());
            if (score > bestScore) {
                bestScore = score;
                best = v;
            }
        }
        return bestScore >= 0.3 ? best : null;
    }

    private double tokenOverlap(String a, String b) {
        String[] tokens = splitWords(a);
        if (tokens.length == 0) return 0;
        int hits = 0;
        for (int i = 0; i < tokens.length; i++) {
            if (tokens[i].length() >= 3 && b.contains(tokens[i])) hits++;
        }
        return (double) hits / tokens.length;
    }

    private String[] splitWords(String s) {
        // no String.split with regex-heavy usage is needed; simple manual split
        int n = 1;
        for (int i = 0; i < s.length(); i++) {
            if (!Character.isLetterOrDigit(s.charAt(i))) n++;
        }
        String[] tmp = new String[n];
        int count = 0;
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                cur.append(c);
            } else if (cur.length() > 0) {
                tmp[count++] = cur.toString();
                cur.setLength(0);
            }
        }
        if (cur.length() > 0) tmp[count++] = cur.toString();
        String[] result = new String[count];
        for (int i = 0; i < count; i++) result[i] = tmp[i];
        return result;
    }

    private CampusVenue findByNameContains(String needle) {
        CampusVenue[] all = all();
        for (int i = 0; i < all.length; i++) {
            if (all[i].getName().toLowerCase().contains(needle)) return all[i];
        }
        return null;
    }
}
