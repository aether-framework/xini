final XiniConfig xini = Xini.parse("#xini 1\nlog = true\nlog.level = \"info\"\n");
final XiniConfig ini = Xini.load(XiniSource.text("app.ini", "[server.tls]\ncert = a.pem\n"));
return List.of(xini.toMap(), xini.toTree(), ini.keys(),
        ini.section(XiniPath.of("server.tls")).getString("cert"));
