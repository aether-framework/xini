final XiniConfig config = Xini.parse("host = example.org\n");
return List.of(config.getString("host"), config.getString("port", "8080"),
        String.valueOf(config.findString("missing")));
