final XiniConfig config = Xini.parse("#xini 1\n[server]\nport = 8080\ntimeout = 30s\n");
return List.of(config.getInt("server.port"), config.getInt("server.backlog", 50),
        config.findDuration("server.timeout"));
