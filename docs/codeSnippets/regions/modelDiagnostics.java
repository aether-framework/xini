final SourceMap sources = evaluator.get(XiniModelQueries.SOURCE_GRAPH, key).sources();
final List<String> messages = evaluator.accumulated(
                XiniModelQueries.MODEL_CHECK, key, Accumulator.DIAGNOSTICS).stream()
        .map(diagnostic -> {
            final Span anchor = diagnostic.anchorSpan();
            if (anchor == null) {
                return diagnostic.code().id();
            }
            final SourceUnit unit = sources.unit(anchor.unit());
            final int start = anchor.range().start();
            return diagnostic.code().id() + " " + (unit.text().lines().lineOf(start) + 1) + ":"
                    + (unit.text().lines().column(start, ColumnUnit.CODE_POINT) + 1);
        })
        .toList();
return messages;
