final List<Object> seen = new ArrayList<>();
final XiniLoadResult loaded = Xini.loader().scripts(profile.policy()).build().tryLoad(file);
final XiniConfig config = loaded.configOrThrow();
final XiniFunction record = config.function("server.record");

if (profile == Profile.DEVELOPMENT) {
    seen.add(record.call(Long.class, 2L));                        // 2
    seen.add(config.getLong("server.attempts"));                  // 2: written in one change of cause SCRIPT
    try {
        record.call(Long.class, 99L);                             // breaks check few
    } catch (final XiniScriptFailedException exception) {
        seen.add(exception.failure().kind());                     // CHECK_FAILED
    }
    seen.add(config.getLong("server.attempts"));                  // still 2: the call changed nothing
} else {
    seen.addAll(loaded.codes());                                  // "XINI2610" per writing function: it warns
    try {
        record.call(Long.class, 2L);
    } catch (final XiniScriptDeniedException exception) {
        seen.add(exception.reason());                             // WRITE_NOT_GRANTED
    }
    seen.add(config.getLong("server.attempts"));                  // 0
}
seen.add(config.bind("server", RetryState.class));                // what the client reads in either profile
return List.copyOf(seen);
