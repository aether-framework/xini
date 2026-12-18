final XiniParse parse = XiniLanguage.xini().parse(SourceUnit.standalone(
        SourceText.of("app.xini", "port: int = ${ self.base + 1 }\n")));
final FileView file = new FileView(parse.tree().root());
final ComputedValueView value = (ComputedValueView) file.rootSection().entries().getFirst().value();
final StructuredBodyView structured = StructuredBodyView.find(value.body());
return structured == null ? "opaque" : structured.tail().toString();
