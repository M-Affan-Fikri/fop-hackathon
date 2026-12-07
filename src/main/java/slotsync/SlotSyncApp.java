package slotsync;

/**
 * SlotSync UM - Pure Java backend entry point.
 * Rules honored: no Java Collections, plain arrays + counters, custom exceptions,
 * file I/O persistence, inheritance hierarchy, AI feature via ILMU API.
 */
public class SlotSyncApp {

    public static void main(String[] args) {
        int port = 8080;
        String dbFile = "slotsync-db.txt";
        String apiKey = System.getenv("ILMU_API_KEY");
        String baseUrl = envOrDefault("ILMU_API_BASE_URL", "https://api.ilmu.ai/v1");
        String model = envOrDefault("ILMU_MODEL", "ilmu-v3.1");
        String visionModel = envOrDefault("ILMU_VISION_MODEL", "ilmu-vision-v1.3");

        for (int i = 0; i < args.length; i++) {
            if ("--port".equals(args[i]) && i + 1 < args.length) port = Integer.parseInt(args[i + 1]);
            if ("--db".equals(args[i]) && i + 1 < args.length) dbFile = args[i + 1];
            if ("--api-key".equals(args[i]) && i + 1 < args.length) apiKey = args[i + 1];
            if ("--base-url".equals(args[i]) && i + 1 < args.length) baseUrl = args[i + 1];
        }

        try {
            Database db = new Database(dbFile);
            IlmuClient ilmu = new IlmuClient(baseUrl, apiKey, model, visionModel);
            CampusVenueCatalog catalog = new CampusVenueCatalog();
            ScheduleOptimizer optimizer = new ScheduleOptimizer(catalog);
            CalendarExporter exporter = new CalendarExporter();

            ApiServer server = new ApiServer(port, db, ilmu, optimizer, exporter);
            System.out.println("SlotSync UM backend running on http://localhost:" + port);
            System.out.println("DB file: " + new java.io.File(dbFile).getAbsolutePath());
            if (apiKey == null || apiKey.isBlank()) {
                System.out.println("WARNING: ILMU_API_KEY not set - AI endpoints will return 502 until it is provided.");
            }
            server.start();
        } catch (java.io.IOException e) {
            System.err.println("Could not bind port " + port + ": " + e.getMessage());
            System.exit(2);
        } catch (SlotsyncException e) {
            System.err.println("Startup failed: " + e.getMessage());
            System.exit(1);
        }
        // start() blocks on the calling thread in practice; keep main simple
        System.out.println("SlotSync UM backend stopped.");
    }

    private static String envOrDefault(String name, String fallback) {
        String v = System.getenv(name);
        return (v == null || v.isBlank()) ? fallback : v;
    }
}
