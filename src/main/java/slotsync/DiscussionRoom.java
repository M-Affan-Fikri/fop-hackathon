package slotsync;

/** Subclass: purpose-built group discussion rooms. */
public class DiscussionRoom extends CampusVenue {

    private final int whiteboards;

    public DiscussionRoom(String id, String name, String zone, String location,
                          double lat, double lng, int capacity, int whiteboards) {
        super(id, name, zone, location, lat, lng, capacity);
        this.whiteboards = whiteboards;
    }

    @Override
    public String describeSpace() {
        return "Bookable discussion room with " + whiteboards + " whiteboard(s), ideal for group work";
    }

    @Override
    public double groupSuitabilityPenalty() {
        return 0.0; // best choice for group meetings
    }

    public int getWhiteboards() { return whiteboards; }
}
