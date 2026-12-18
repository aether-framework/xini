final OpenTarget module = OpenTarget.module("app.prod", Span.of(SourceId.of(0), 0, 1));
final OpenTarget file = OpenTarget.file("base.xini", Span.of(SourceId.of(0), 9, 10));
return module.isModule() && file.isFile();
