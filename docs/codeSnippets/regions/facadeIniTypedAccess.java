final XiniConfig config = Xini.load(XiniSource.text("app.ini", "port = 8080\ndebug = yes\n"));
final int port = config.getInt("port");
final boolean debug = config.lenient().getBoolean("debug");
return List.of(port, debug);
