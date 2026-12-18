final XiniValue bare = new XiniValue.Text("8080", XiniType.STRING, "8080");
final XiniValue quoted = new XiniValue.Text("8080", XiniType.STRING, "\"8080\"");
return List.of(LiteralClassifier.accessValue(bare).kind(), LiteralClassifier.accessValue(quoted).kind());
