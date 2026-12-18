final XiniMemoryFiles files = XiniMemoryFiles.create().put("server.xini", """
        #xini 1
        [server]
        max_players = 100
        """);
final XiniConfig config = Xini.load(XiniSource.memory(files, "server.xini"));
// an operator saves the file halfway through an edit
files.put("server.xini", """
        #xini 1
        [server]
        max_players = "150
        """);
final XiniReloadResult result = config.tryReload();
return List.of(result.hasErrors(), result.codes(), config.getInt("server.max_players"));
