final XiniAuditReport report = evaluator.get(XiniScriptQueries.AUDIT, load);
final List<String> lines = new ArrayList<>();
for (final AuditedFile file : report.files()) {
    lines.add(file.resource() + " " + file.effective().keyword() + " " + file.contentHash());
}
lines.add("secrets " + report.secrets());
return lines;
