final FileView file = XiniDocument.parse("app.ini", "[server]\nport = 8080\n").view();
return file == null ? "missing" : file.syntax().kind().name();
