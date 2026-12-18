final XiniParse parse = XiniLanguage.xini().parse(SourceUnit.standalone(
        SourceText.of("app.xini", "secret [db]\nread-only port: int = 5432 ; default\n")));
final SectionView db = new FileView(parse.tree().root()).sections().get(0);
final EntryView port = db.entries().get(0);
return db.modifiers().get(0).name() + " " + db.path().segments().get(0).text() + "."
        + port.keyPath().segments().get(0).text() + ": " + port.type().type().name();
