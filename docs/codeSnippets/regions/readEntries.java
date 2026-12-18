final XiniParse parse = XiniLanguage.ini().parse(
        SourceUnit.standalone(SourceText.of("app.ini", "[server]\nport = \"8080\"\n")));
final FileView file = new FileView(parse.tree().root());
final SectionView server = file.sections().get(0);
final EntryView port = server.entries().get(0);
final PlainValueView value = (PlainValueView) port.value();
return server.name() + "." + port.key() + "=" + value.unquotedText();
