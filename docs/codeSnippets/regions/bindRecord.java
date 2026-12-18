final XiniConfig config = Xini.parse("#xini 1\n[server]\nhost = localhost\nport = 25565\n"
        + "max_players = 100\n[server.tls]\nenabled = true\ncert = server.pem\n");
final Server server = config.bind("server", Server.class);
return server;
