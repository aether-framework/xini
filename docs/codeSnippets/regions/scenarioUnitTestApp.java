private final XiniConfig config;

public Server(@NotNull final XiniConfig config) {
    this.config = config;
}

public int port() {
    return this.config.getInt("server.port", 8080);
}

public void rememberPort(final int port) {
    this.config.set("server.port", port);
    this.config.save();
}
