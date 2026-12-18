@NotNull
public static List<Object> part2(@NotNull final Path configDir) {
    final XiniConfig config = Xini.load(configDir.resolve("server.xini"));
    return List.of(config.getInt("server.port"), config.getInt("server.max_players"));
}
