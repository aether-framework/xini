final XiniConfig config = Xini.parse("""
        #xini 1
        [world]
        name = "Avalon"
        """);
final boolean exists = config.section("lobby").exists();
try {
    config.requireSection("lobby");
    return List.of(exists, "unexpected");
} catch (final XiniMissingKeyException exception) {
    return List.of(exists, exception.code(), exception.getMessage());
}
