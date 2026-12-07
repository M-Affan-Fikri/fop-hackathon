package slotsync;

/**
 * INHERITANCE HIERARCHY (mandatory rule):
 *
 *   CampusVenue (abstract parent)
 *   ├── DiscussionRoom      - purpose-built group study rooms (library, FSKTM, KPS pods)
 *   ├── StudyLounge         - residential college (KK1-KK13) lounges
 *   ├── ComputerLab         - FSKTM computer labs
 *   ├── CafeteriaVenue      - eateries usable for informal group work
 *   └── QuietStudyArea      - reading halls and silent zones
 *
 * Each subclass overrides describeSpace() (polymorphism) and contributes its own
 * suitability score used by the ScheduleOptimizer when ranking venues.
 */
public abstract class CampusVenue {

    private final String id;
    private final String name;
    private final String zone;      // FSKTM, CENTRAL_LIBRARY, RESIDENTIAL_COLLEGE, ...
    private final String location;  // human-readable location line
    private final double latitude;
    private final double longitude;
    private final int capacity;

    protected CampusVenue(String id, String name, String zone, String location,
                          double latitude, double longitude, int capacity) {
        this.id = id;
        this.name = name;
        this.zone = zone;
        this.location = location;
        this.latitude = latitude;
        this.longitude = longitude;
        this.capacity = capacity;
    }

    /** Polymorphic hook: each venue type describes itself for recommendations. */
    public abstract String describeSpace();

    /** Polymorphic hook: suitability bonus for group work (lower = better). */
    public abstract double groupSuitabilityPenalty();

    /** Great-circle distance in km to another venue (haversine). */
    public double distanceKmTo(CampusVenue other) {
        double lat1 = Math.toRadians(this.latitude);
        double lat2 = Math.toRadians(other.latitude);
        double dLat = Math.toRadians(other.latitude - this.latitude);
        double dLng = Math.toRadians(other.longitude - this.longitude);
        double h = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * 6371.0 * Math.asin(Math.sqrt(h));
    }

    public boolean canSeat(int groupSize) {
        return capacity >= groupSize;
    }

    public String getId() { return id; }
    public String getName() { return name; }
    public String getZone() { return zone; }
    public String getLocation() { return location; }
    public double getLatitude() { return latitude; }
    public double getLongitude() { return longitude; }
    public int getCapacity() { return capacity; }
}
