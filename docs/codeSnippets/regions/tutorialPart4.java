@NotNull
public static List<Object> part4(@NotNull final Path configDir) {
    final XiniConfig config = Xini.loader()
            .quantity("Ticks", Ticks.class)
            .load(configDir.resolve("server.xini"));

    final Ticks respawn = config.get("gameplay.respawn", Ticks.class);
    final Ticks payday = config.get("gameplay.payday", Ticks.class);
    return List.of(respawn, payday);
}
