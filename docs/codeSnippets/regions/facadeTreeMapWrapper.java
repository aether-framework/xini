final XiniConfig section = Xini.parse("#xini 1\n[s.limits]\na = 1\n");
final XiniConfig value = Xini.parse("#xini 1\n[s]\nlimits = {a = 1}\n");
return List.of(section.toTree(), value.toTree());
