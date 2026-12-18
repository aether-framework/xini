final XiniConfig config = Xini.parse("#xini 1\n[server]\nport = 8080\nvolatile label = local\n"
        + "read-only maximum = 100\n");
config.set("server.port", 9090);
config.set("server.label", "preview");
final String refusal;
try {
    config.set("server.maximum", 200);
    throw new AssertionError("read-only write succeeded");
} catch (final XiniReadOnlyException failure) {
    refusal = failure.code();
}
return List.of(config.getInt("server.port"), config.getString("server.label"),
        config.isModified("server.port"), config.hasUnsavedChanges(), refusal);
