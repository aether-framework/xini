final XiniConfig config = Xini.loader().strictStrings()
        .load(XiniSource.text("server.xini", "#xini 1\n[server]\nport: int = 8080\n"));
try {
    config.getString("server.port");
    return List.of("unexpected");
} catch (final XiniTypeException exception) {
    return List.of(exception.code(), config.getInt("server.port"));
}
