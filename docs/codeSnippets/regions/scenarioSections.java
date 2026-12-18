final XiniConfig config = Xini.load(file);
final XiniSection server = config.section("server");

final int port = server.getInt("port");                       // paths are relative to the view
final boolean tls = server.getBoolean("tls.enabled");         // ... and reach into sub-sections
final XiniSection upload = server.section("limits.upload");
final long maxBytes = upload.getLong("max_bytes");

final List<String> lines = new ArrayList<>();
for (final XiniEntry entry : server.entries()) {              // the pairs of the section and below
    lines.add(entry.path() + " = " + entry.value().text() + " (line " + entry.origin().line() + ")");
}

final XiniSection missing = config.section("database");       // never null
return List.of(port, tls, maxBytes, server.ownKeys(), server.keys(), server.sections().size(), lines,
        missing.exists(), missing.getInt("pool", 4));
