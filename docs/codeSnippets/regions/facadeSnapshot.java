final XiniSnapshot snapshot = config.snapshot();
return snapshot.files().getFirst().name() + "@" + snapshot.revision();
