enum Level { DEBUG, INFO, WARN }
final XiniKey<Integer> port = XiniKey.ofInt("server.port")
        .withDefault(8080)
        .check(value -> value >= 1 && value <= 65_535, "be between 1 and 65535");
final XiniKey<String> host = XiniKey.ofString("server.host").withDefault("0.0.0.0");
final XiniKey<Level> logLevel = XiniKey.ofEnum("log.level", Level.class).withDefault(Level.INFO);
return XiniSchema.of(port, host, logLevel);
