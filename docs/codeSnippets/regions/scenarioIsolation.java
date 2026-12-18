// The isolation lives as long as the configurations that read through it: both are read inside the block,
// and leaving it closes the isolation and ends the worker. The pool starts with the first script.
try (XiniIsolation isolation = XiniIsolation.builder()
        .task(IsolatedRetryTask.class)                           // the worker's grants: scripts and jitter_ms
        .settings(IsolationSettings.defaults()
                .withWorkers(1)
                .withWallTime(Duration.ofSeconds(10)))           // a worker that hangs is ended and replaced
        .build()) {
    final XiniLoader loader = Xini.loader()
            .executor(isolation)                                 // adopts the task's policy
            .limits(XiniLimits.defaults().withMaxScriptSteps(100_000))
            .build();

    final XiniConfig poolFile = loader.load(config.resolve("pool.xini"));
    final Pool pool = poolFile.bind("pool", Pool.class);         // workers computed in the worker: 8

    final XiniConfig retryFile = loader.load(config.resolve("retry.xini"));
    final long wait = retryFile.getLong("server.wait");          // 1530: jitter_ms ran in the worker too
    return List.of(pool, wait);
}
