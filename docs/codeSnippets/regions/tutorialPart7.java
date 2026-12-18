@NotNull
public static List<Object> part7(@NotNull final Path configDir) {
    final XiniConfig config = Xini.loader()
            .root(configDir)
            .quantity("Ticks", Ticks.class)
            .load(configDir.resolve("server.xini"));

    config.set("server.max_players", 128);
    final List<Path> written = config.trySave().writtenFiles().stream()
            .map(Path::getFileName).toList();
    return List.of(config.getInt("server.max_players"), written);
}
