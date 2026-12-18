final XiniLexer lexer = XiniLexer.xini();
final TokenBuffer tokens = Tokenizer.tokenize(
        SourceUnit.standalone(SourceText.of("app.xini", "port: int = 8080 ; default\n")),
        XiniKind.VOCABULARY,
        lexer.lexer(),
        LexOptions.defaults().withInitialModes(lexer.initialModes()));
return tokens.dump();
