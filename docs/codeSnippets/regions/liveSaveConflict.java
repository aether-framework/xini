final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini",
        "#xini 1\n[server]\nhost = localhost\nport = 8080\n");
final XiniConfig config = Xini.load(XiniSource.memory(files, "app.xini"));
config.set("server.port", 9090);
// another program writes the file
files.put("app.xini", "#xini 1\n[server]\nhost = example.test\nport = 8080\n");
final XiniSaveResult refused = config.trySave();          // CONFLICT: nothing written
config.reload(ReloadOptions.defaults().keepPending());    // new file, 9090 applied again
config.save();                                            // writes 9090 into the new file
final XiniSaveResult.Status status = refused.files().getFirst().status();
return List.of(status, refused.codes(), files.text("app.xini"));
