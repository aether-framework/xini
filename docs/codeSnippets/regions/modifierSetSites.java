final ModifierSet modifiers = ModifierSet.empty().with(XiniModifier.SECRET, site);
return modifiers.site(XiniModifier.SECRET).equals(site);
