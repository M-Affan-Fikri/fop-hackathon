package slotsync;

/** Subclass: quiet study areas such as reading halls. */
public class QuietStudyArea extends CampusVenue {

    public QuietStudyArea(String id, String name, String zone, String location,
                          double lat, double lng, int capacity) {
        super(id, name, zone, location, lat, lng, capacity);
    }

    @Override
    public String describeSpace() {
        return "Silent reading area - suitable only for quiet individual work";
    }

    @Override
    public double groupSuitabilityPenalty() {
        return 0.20;
    }
}
