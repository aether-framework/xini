final XiniConfig config = Xini.load(file);
return List.of("Hello, " + config.getString("general.name"));
