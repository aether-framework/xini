final XiniPath malformed = XiniPath.tryParse("a..b");
final boolean same = XiniPath.parse("logging.\"file.name\"")
        .equals(XiniPath.of("logging", "file.name"));
return List.of(malformed == null, same);
