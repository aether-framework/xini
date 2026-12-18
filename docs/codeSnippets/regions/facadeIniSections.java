final XiniConfig opaque = Xini.load(XiniSource.text("app.ini", "[server.tls]\ncert = c\n"));
final XiniConfig split = Xini.loader().iniSectionSeparator('.').load(
        XiniSource.text("app.ini", "[server.tls]\ncert = c\n"));
return List.of(opaque.getString("\"server.tls\".cert"), split.getString("server.tls.cert"));
