package slotsync;

/** Subclass: computer labs (FSKTM). */
public class ComputerLab extends CampusVenue {

    private final int workstations;

    public ComputerLab(String id, String name, String zone, String location,
                       double lat, double lng, int capacity, int workstations) {
        super(id, name, zone, location, lat, lng, capacity);
        this.workstations = workstations;
    }

    @Override
    public String describeSpace() {
        return "Computer lab with " + workstations + " workstations for coding sessions";
    }

    @Override
    public double groupSuitabilityPenalty() {
        return 0.10;
    }

    public int getWorkstations() { return workstations; }
}
