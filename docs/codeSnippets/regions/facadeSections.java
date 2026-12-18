final XiniConfig config = Xini.parse("#xini 1\n[server]\nhost = \"0.0.0.0\"\nport = 8080\n"
        + "[server.tls]\nenabled = true\n[server.limits.upload]\nmax_bytes = 10485760L\n");
final XiniSection server = config.section("server");
final XiniSection database = config.section("database");
return List.of(server.getInt("port"), server.getBoolean("tls.enabled"), server.ownKeys(), server.keys(),
        server.sections().size(), database.exists(), database.getInt("pool", 4));
