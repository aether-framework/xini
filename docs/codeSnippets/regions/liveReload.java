final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini",
        "#xini 1\n[server]\nhost = localhost\nport = 8080\n");
final XiniConfig config = Xini.load(XiniSource.memory(files, "app.xini"));
config.set("server.port", 9090);
files.put("app.xini", "#xini 1\n[server]\nhost = example.test\nport = 8080\n");
final boolean stale = config.isStale();
final XiniReloadResult result = config.tryReload(ReloadOptions.defaults().keepPending());
return List.of(stale, result.changedPaths().toString(), config.getString("server.host"),
        config.getInt("server.port"));
