final XiniConfig config = Xini.parse("#xini 1\n[server]\nport = 8080\n");
final LocalServer server = config.section("server")
        .bind(LocalServer.class, MethodHandles.lookup());
return server.port();
