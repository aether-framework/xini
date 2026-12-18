final XiniAudit audit = Xini.audit(source);
final List<String> findings = new ArrayList<>();
for (final XiniAudit.ExternDeclaration function : audit.hostFunctions()) {
    findings.add("host function " + function.name() + " at line " + function.line());
}
for (final XiniAudit.ScriptItem script : audit.scripts()) {
    findings.add(script.kind() + " at line " + script.line() + ", analysed " + script.analysed());
}
for (final XiniPath secret : audit.secrets()) {
    findings.add("secret " + secret);
}
if (!audit.isComplete()) {
    findings.add("incomplete");
}
return findings;
