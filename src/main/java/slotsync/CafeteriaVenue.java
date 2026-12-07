package slotsync;

/** Subclass: cafeterias / food courts usable for informal group work. */
public class CafeteriaVenue extends CampusVenue {

    public CafeteriaVenue(String id, String name, String zone, String location,
                          double lat, double lng, int capacity) {
        super(id, name, zone, location, lat, lng, capacity);
    }

    @Override
    public String describeSpace() {
        return "Food court corner, informal and noisy but no booking needed";
    }

    @Override
    public double groupSuitabilityPenalty() {
        return 0.30;
    }
}
