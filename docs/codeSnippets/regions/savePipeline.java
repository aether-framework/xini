final SavePlan plan = XiniStore.builder().fileStore(files).paths(paths).build()
        .plan(evaluator, load, changes);
final SaveResult result = XiniStore.builder().fileStore(files).paths(paths).build()
        .save(plan, XiniSaveOptions.defaults());
return result.files().getFirst().status();
