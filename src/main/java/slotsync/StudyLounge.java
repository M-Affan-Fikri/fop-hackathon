package slotsync;

/** Subclass: residential college (KK1-KK13) study lounges. */
public class StudyLounge extends CampusVenue {

    private final String collegeName;

    public StudyLounge(String id, String name, String zone, String location,
                       double lat, double lng, int capacity, String collegeName) {
        super(id, name, zone, location, lat, lng, capacity);
        this.collegeName = collegeName;
    }

    @Override
    public String describeSpace() {
        return collegeName + " common-area lounge, walkable from residential blocks";
    }

    @Override
    public double groupSuitabilityPenalty() {
        return 0.05;
    }

    public String getCollegeName() { return collegeName; }
}
