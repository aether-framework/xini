final XiniExport options = XiniExport.json().withSecrets(XiniExport.Secrets.REVEAL);
return XiniExporter.export(snapshot, ExportValues.NONE, options, Cancellation.NONE).text();
