final TokenBuffer tokens = LexerExamples.scriptTokens();
final int close = tokens.size() - 2;
return (tokens.flags(close) & XiniLexer.REGION_END) != 0;
