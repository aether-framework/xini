final XiniConfig config = Xini.parse("#xini 1\n[server]\nhost = localhost\nport = 8080\n"
        + "read-only maximum = 100\n");
config.edit(tx -> {
    tx.set("server.host", "example.test");
    tx.set("server.port", 8443);
});
final XiniEditResult refused = config.tryEdit(tx -> tx.set("server.maximum", 200));
return List.of(config.getString("server.host"), config.getInt("server.port"),
        config.unsavedChanges().size(), refused.codes());
