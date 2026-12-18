final XiniLexer lexer = XiniLexer.xini();
final TokenBuffer tokens = Tokenizer.tokenize(
        SourceUnit.standalone(SourceText.of("app.xini", "x = ${ 1 + 2 }")),
        XiniKind.VOCABULARY,
        lexer.lexer(),
        LexOptions.defaults().withInitialModes(lexer.initialModes()));
return tokens;
