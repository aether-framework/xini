final XiniLimits limits = XiniLimits.strict().withMaxKeys(500);
final XiniConfig config = Xini.loader().limits(limits).load(
        XiniSource.text("#xini 1\na = 1\nb = 2\nc = 3\n"));
return limits.maxKeys() + ":" + config.getInt("c");
