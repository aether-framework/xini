final AtomicBoolean stop = new AtomicBoolean(true);
final XiniLoader loader = Xini.loader().host(XiniHostOptions.none().cancellation(stop::get)).build();
try {
    loader.load(XiniSource.text("app.xini", "port = 8080\n"));
    return "loaded";
} catch (final XiniCancelledException cancelled) {
    return cancelled.code();                                // XINI5014
}
