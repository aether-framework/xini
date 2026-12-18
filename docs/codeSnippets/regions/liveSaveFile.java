final XiniConfig config = Xini.load(file);
config.set("server.port", 9090);                        // readers see 9090 at once
final boolean before = config.hasUnsavedChanges();      // true: the file still holds 8080
config.save();                                          // writes 9090 into the file
return List.of(before, config.hasUnsavedChanges());     // true, then false
