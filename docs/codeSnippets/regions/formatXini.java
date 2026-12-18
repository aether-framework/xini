final XiniFormatResult result = XiniFormatter.create().format(SourceUnit.standalone(
        SourceText.of("app.xini", "#xini 1\nsecret read-only [db]\nport:int=5432\n")));
return result.text();
