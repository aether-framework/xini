final XiniConfig config = Xini.parse("#xini 1\n[server]\nhost = localhost\n");
final XiniResult<Server> result = config.section("server").tryBind(Server.class);
return result.codes();
