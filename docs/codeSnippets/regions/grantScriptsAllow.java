final XiniConfig config = Xini.loader()
        .scripts(ScriptMode.ALLOW)
        .load(file);
return config.getInt("server.max_players");
