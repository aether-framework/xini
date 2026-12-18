final XiniConfig config = Xini.loader()
        .define("ENV", "production")
        .load(file);
out.println("max_players " + config.getInt("server.max_players"));
