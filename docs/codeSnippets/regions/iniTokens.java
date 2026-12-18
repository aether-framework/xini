final XiniLexer lexer = XiniLexer.ini(XiniProfile.INI_1);
final TokenBuffer tokens = Tokenizer.tokenize(
        SourceUnit.standalone(SourceText.of("app.ini", "port = 8080\n")),
        XiniKind.VOCABULARY,
        lexer.lexer(),
        LexOptions.defaults().withInitialModes(lexer.initialModes()));
return tokens.dump();
