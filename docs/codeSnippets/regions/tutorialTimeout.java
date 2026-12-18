@NotNull
public static Duration timeout(@NotNull final Path configDir) {
    final XiniConfig config = Xini.load(configDir.resolve("server.xini"));
    return config.getDuration("server.timeout");
}
