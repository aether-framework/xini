final XiniParse parse = XiniLanguage.xini().parse(SourceUnit.standalone(
        SourceText.of("fragment.xini", "items = [1,\n")));
return switch (parse.status()) {
    case COMPLETE -> "ready";
    case EMPTY -> "empty";
    case INCOMPLETE -> "continue";
    case INVALID -> "reject";
    default -> "unknown";
};
