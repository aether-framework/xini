final XiniConfig inside = Xini.loader()
        .scripts(ScriptMode.DENY)
        .scriptsBelow(trusted, ScriptMode.ALLOW)
        .load(file);
final XiniConfig outside = Xini.loader()
        .scripts(ScriptMode.DENY)
        .scriptsBelow(other, ScriptMode.ALLOW)
        .load(file);
try {
    outside.getInt("server.max_players");
    return List.of("computed");
} catch (final XiniScriptDeniedException exception) {
    return List.of(String.valueOf(inside.getInt("server.max_players")),
            exception.reason().name());
}
