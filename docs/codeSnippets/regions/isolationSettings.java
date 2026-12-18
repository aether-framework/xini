final IsolationSettings settings = IsolationSettings.defaults()
        .withWorkers(2)
        .withHeapBytes(512L * 1024 * 1024)
        .withWallTime(Duration.ofSeconds(30));
final long seconds = settings.wallTime().toSeconds();
return settings.workers() + " workers, " + seconds + " s";   // 2 workers, 30 s
