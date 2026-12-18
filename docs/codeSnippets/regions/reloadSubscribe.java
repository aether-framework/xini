final XiniMemoryFiles files = XiniMemoryFiles.create().put("server.xini", """
        #xini 1
        [server]
        max_players = 100
        """);
final XiniConfig config = Xini.load(XiniSource.memory(files, "server.xini"));
final List<String> seen = new ArrayList<>();
final XiniSubscription subscription = config.onChange("server", change -> seen.add(
        change.cause() + " " + change.changedPaths() + " "
                + change.current().getInt("server.max_players")));
final boolean silent = seen.isEmpty();                  // true: nothing changed yet
