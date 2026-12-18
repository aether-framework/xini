public static final XiniKey<Integer> PORT = XiniKey.ofInt("server.port")
        .withDefault(8080)
        .check(port -> port >= 1 && port <= 65_535, "be between 1 and 65535");

public static final XiniKey<String> HOST = XiniKey.ofString("server.host").withDefault("0.0.0.0");

public static final XiniKey<Level> LOG_LEVEL = XiniKey.ofEnum("log.level", Level.class)
        .withDefault(Level.INFO);

public static final XiniSchema SCHEMA = XiniSchema.of(PORT, HOST, LOG_LEVEL);

public enum Level {
    DEBUG,
    INFO,
    WARN
}
