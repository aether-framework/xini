@NotNull
public static List<Object> part5(@NotNull final Path configDir) {
    final XiniConfig config = Xini.loader()
            .root(configDir)
            .quantity("Ticks", Ticks.class)
            .load(configDir.resolve("server.xini"));

    final String url = config.getString("database.url");
    final int pool = config.getInt("database.pool");
    final Ticks respawn = config.get("gameplay.respawn", Ticks.class);
    final int port = config.getInt("server.port");
    return List.of(url, pool, respawn, port);
}
