// files.put stands for the operator who edits the file
files.put("server.xini", """
        #xini 1
        [server]
        max_players = 150
        """);
if (config.isStale()) {
    config.reload();
}
subscription.close();
return List.of(silent, seen, config.getInt("server.max_players"));
