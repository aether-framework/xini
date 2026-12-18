final BuiltinSignatures builtins = BuiltinSignatures.standard();
final CheckType names = CheckType.listOf(CheckType.STRING);
final BuiltinSignature first = builtins.member(names, "first");
final CheckType result = first.result().instantiate(first.receiver().bind(names));
return List.of(first.id(), first.text(), result.name());
