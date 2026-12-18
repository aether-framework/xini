final XiniConfig config = Xini.load(file);
try {
    return List.of(String.valueOf(config.getInt("server.max_players")));
} catch (final XiniScriptDeniedException exception) {
    return List.of(exception.code(), exception.effectiveMode().keyword(),
            exception.reason().name());
}
