final XiniLanguage language = XiniLanguage.ini(
        XiniParseOptions.defaults().withProfile(XiniProfile.WINDOWS));
final XiniParse parse = language.parse(SourceUnit.standalone(
        SourceText.of("server.ini", "[Server]\nPort = 80\nPORT = 81\n")));
final FileView file = new FileView(parse.tree().root());
final DocumentNames names = DocumentNames.of(
        file, language, XiniLoadOptions.NO_INI_SECTION_SEPARATOR, Cancellation.NONE);

final XiniPath section = names.section(XiniPath.of("SERVER"));
final XiniPath key = names.key(section, XiniPath.of("PORT"));
final String path = section.resolve(key).toString();  // "Server.Port"
