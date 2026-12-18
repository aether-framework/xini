final XiniParse parse = XiniLanguage.xini().parse(SourceUnit.standalone(
        SourceText.of("app.xini", "#xini 1\n#include 'base.xini'\n#include? 'local.ini'\n[server]\n")));
final HeaderView header = new FileView(parse.tree().root()).header();
final List<String> paths = new ArrayList<>();
if (header != null) {
    for (final DirectiveView directive : header.directives()) {
        if (directive instanceof IncludeDirectiveView include && include.path() != null) {
            paths.add(include.path().text());
        }
    }
}
return String.join(" ", paths);   // 'base.xini' 'local.ini'
