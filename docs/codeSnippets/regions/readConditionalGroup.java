final XiniParse parse = XiniLanguage.xini().parse(SourceUnit.standalone(SourceText.of("app.xini",
        "[server]\n#if PROFILE == \"prod\"\nworkers = 32\n#else\nworkers = 2\n#endif\n")));
final SectionView server = new FileView(parse.tree().root()).sections().getFirst();
final ConditionalGroupView group = server.conditionalGroups().getFirst();
final List<String> keys = new ArrayList<>();
for (final ConditionalBranchView branch : group.branches()) {
    for (final EntryView entry : branch.entries()) {
        keys.add(branch.branchKind() + ":" + entry.keyPath().segments().getFirst().text());
    }
}
return String.join(" ", keys);   // IF:workers ELSE:workers
