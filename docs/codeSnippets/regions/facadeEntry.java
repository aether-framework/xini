final XiniEntry entry = Xini.parse("#xini 1\n[server]\nport = 8080\n").entry("server.port");
return List.of(entry.key(), entry.type().name(), Integer.toString(entry.origin().line()));
