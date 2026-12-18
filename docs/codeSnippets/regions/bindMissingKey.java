final XiniConfig config = Xini.parse("""
        #xini 1
        [server]
        host = "localhost"
        port = 25565
        max_players = 100
        """);
final XiniResult<Server> result = config.section("server").tryBind(Server.class);
return List.of(result.codes(), result.diagnostics().getFirst().message(), result.render());
