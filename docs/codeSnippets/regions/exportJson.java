final ExportResult result = XiniExporter.export(
        snapshot, ExportValues.NONE, XiniExport.json().withIndent(0), Cancellation.NONE);
return result.text();
