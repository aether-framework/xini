final XiniPath port = XiniPath.parse("server.http.port");
final XiniPath file = XiniPath.of("logging", "file.name");
final XiniPath parent = port.parent();
final XiniPath tls = parent.child("tls");
return List.of(port.toString(), file.toString(), parent.toString(), tls.toString());
