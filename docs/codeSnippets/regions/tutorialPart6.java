@NotNull
public static Server part6(@NotNull final Path configDir) {
    final XiniConfig config = Xini.loader()
            .root(configDir)
            .quantity("Ticks", Ticks.class)
            .load(configDir.resolve("server.xini"));

    return config.bind("server", Server.class, BindOptions.defaults().ignoreUnknownKeys());
}
