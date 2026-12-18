final XiniParse parse = XiniLanguage.ini(XiniParseOptions.defaults().withProfile(XiniProfile.CONFIGPARSER))
        .parse(SourceUnit.standalone(SourceText.of("setup.cfg", "[options]\npackages =\n    a\n    b\n")));
final EntryView entry = new FileView(parse.tree().root()).sections().get(0).entries().get(0);
final PlainValueView value = (PlainValueView) entry.value();
return entry.key() + "=" + value.rawText().replace("\n", "|") + " " + value.continuationLines().size();
