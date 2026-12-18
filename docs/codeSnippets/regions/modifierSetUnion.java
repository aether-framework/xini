final ModifierSet inherited = ModifierSet.empty().with(XiniModifier.SECRET, header);
final ModifierSet written = ModifierSet.empty().with(XiniModifier.READ_ONLY, entry);
final ModifierSet effective = written.union(inherited);
return effective.asSet();
