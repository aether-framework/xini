final XiniConfig config = Xini.load(file);

// maxPlayers binds the key max_players; tls binds the sub-section; motd is absent and therefore empty
final Server server = config.bind("server", Server.class);

// the same without reflection: a mapper is a lambda over a section
final XiniMapper<Tls> tlsMapper = section -> new Tls(section.getBoolean("enabled", false),
        section.getString("cert"));
final Tls tls = config.section("server.tls").map(tlsMapper);
return List.of(server, tls);
