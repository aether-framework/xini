@NotNull
public static List<Object> part3(@NotNull final Path configDir) {
    final XiniConfig config = Xini.load(configDir.resolve("server.xini"));
    final XiniSection server = config.section("server");

    final boolean tls = server.getBoolean("tls.enabled");
    final String cert = server.getString("tls.cert");
    return List.of(tls, cert, limits(server.section("limits")));
}
