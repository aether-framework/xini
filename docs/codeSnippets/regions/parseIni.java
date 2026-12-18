final XiniParse parse = XiniLanguage.ini().parse(
        SourceUnit.standalone(SourceText.of("app.ini", "[server]\nport = \"8080\"\n")));
return parse.tree().root().kind().name() + " " + parse.hasErrors();
