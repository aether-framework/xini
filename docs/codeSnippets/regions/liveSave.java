final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini",
        "#xini 1\n[server]\nport = 8080 ; behind the proxy\n");
final XiniConfig config = Xini.load(XiniSource.memory(files, "app.xini"));
config.set("server.port", 9090);
final XiniSaveResult preview = config.previewSave();
config.save();
return List.of(preview.files().getFirst().edits().getFirst().replacement(),
        files.text("app.xini"), config.hasUnsavedChanges());
