final ExportResult result = XiniExporter.export(
        snapshot, ExportValues.NONE, XiniExport.flatXini().withOrigins(true), Cancellation.NONE);
return result.text();
