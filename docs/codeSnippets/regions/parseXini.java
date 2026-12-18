final XiniParse parse = XiniLanguage.xini().parse(SourceUnit.standalone(
        SourceText.of("app.xini", "secret [db]\nread-only port: int = 5432 ; default\n")));
return parse.tree().root().kind().name() + " " + parse.hasErrors();
