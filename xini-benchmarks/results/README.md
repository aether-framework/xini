# Benchmark results

This directory holds one JMH JSON file for each recorded run and one summary row per run. The JSON is the source of
truth for scores, errors, units, parameters and confidence intervals; the table highlights only selected comparisons.

## Build and run

From the project directory:

```text
mvn -B -pl xini-benchmarks -am package -DskipTests
java -jar xini-benchmarks/target/benchmarks.jar '<regex>' -rf json \
     -rff xini-benchmarks/results/<yyyy-MM-dd>-<topic>.json
```

`-am` is required because nothing of XINI is installed; skip tests with `-DskipTests`, never with
`-Dmaven.test.skip`. Omit `'<regex>'` to run the complete suite. Add `-prof gc` to include allocation rate and
normalized bytes per operation. The default `jmh-result.json` and `cp.txt` names are ignored by Git, so a run intended
for comparison must write to a dated file in this directory.

Scores document observed performance; they never gate a build. The build compiles the benchmarks and runs a smoke test
that calls every benchmark method once outside JMH; it starts no JMH run.

## Recording a run

A recorded run is a dated JSON file plus one row in the table below with:

- the CPU, the number of logical CPUs, the RAM, the JDK and the operating system;
- the exact command;
- `/proc/loadavg` before and after the run.

Take a run on a quiet machine. A run under load carries the suffix `-provisional` in its file name and is not a
baseline.

## Fixtures

- INI load (`IniLoadBenchmark`): a file `bench.ini` of 1,000 or 100,000 keys. Every hundredth key is preceded by a
  header `[section_NNNN]`; a key line reads `key_NNNNNN = value_N` with a six-digit key number and an unpadded value.
  Line feeds only, ASCII. The files are 23,040 and 2,503,890 bytes. The loader runs with the file and total size limit
  raised to 4 MiB and the key limit to 200,000, because the large file exceeds the default limits; syntax and script
  limits stay at their defaults. The benchmarks call `load`, so a fixture that reports an error fails the benchmark
  instead of timing the error path. `loadBytes` reads an in-memory source; `loadFile` also reads the file from disk.
- Typed read (`TypedReadBenchmark`): a file `typed.xini` that starts with the format marker `#xini 1` and holds 250
  sections `[service_N]` with the keys `port`, `name`, `enabled` and `timeout` (1,000 keys, 19,055 bytes). The reads
  address `service_125`, the middle section, by dotted path.
- Include graph (`IncludeGraphBenchmark`): a flat graph of 1, 16 or 256 in-memory files under the default limits.
  `root.xini` holds `#xini 1`, one `#include 'part_N.xini'` line for each part, then `[root]` with `name = root`;
  each `part_N.xini` holds `#xini 1`, `[part_N]` and `key_0 = 0` to `key_9 = 9`. A snapshot counts 1, 151 or 2,551
  keys. 256 is the default ceiling on the files of one load; one file more reports `XINI1408`. Unit: milliseconds.
- Computed value (`ComputedValueBenchmark`): `answer.xini` with `[calc]`, `base = 21` and
  `answer = ${ self.base * 2 }`, loaded through the facade with the script ceiling `ALLOW`. `load` loads only,
  `loadAndFirstRead` loads and reads `calc.answer` (42), `memoisedRead` reads it again on a configuration where it
  is already computed. Unit: microseconds.
- Executors (`ExecutorBenchmark`): the same text at the runtime level, wired as the facade wires a load, with no
  host grants. `executor=pool` runs the script on the shared evaluation pool, `executor=caller` on the reading
  thread. `firstRead` builds cells, program and executor and closes the executor; it excludes script compilation, which the
  load caches and setup has already done; `memoisedRead` reads from settled
  cells through an executor kept open for the trial. Unit: microseconds.
- Parallel first reads (`ParallelReadBenchmark`): `computed.xini` with 64 pairs `base_i = i` and
  `value_i = ${ self.base_i * 2 }`. An invocation-level setup loads it afresh, then 1, 4 or 16 daemon reader threads
  read all 64 computed keys; the sum is 4032. One reader is the serial baseline. Unit: milliseconds.
- Edit and save (`EditSaveBenchmark`): the typed file; each call sets `service_125.port` to 9000 or 9001 in turn,
  so every save writes, and saves. `editAndSaveMemory` saves to in-memory files, `editAndSaveFile` to a file in a
  private temporary directory that teardown removes. Unit: milliseconds.
- Format (`FormatBenchmark`): `input=typed` is the typed file, `input=scripted` a file `scripted.xini` with
  `#scripts allow` and 250 sections `[service_N]` holding `port:int=<8000+N>`, `next = ${self.port+1}`,
  `check valid = self.port>0&&self.port<65536` and `label = ${ "s-" + self.port }`. `formatChanged` formats the text
  with the spaces around the first `=` of each key line removed (status `FORMATTED`); `formatUnchanged` formats the
  formatter's own output (status `UNCHANGED`). Unit: milliseconds.
- Re-analysis (`ReanalysisBenchmark`): an analysis host with the XINI language features over the include graph,
  parts on a map-backed disk under `file:///w/`, the root `file:///w/root.xini` open as an overlay. `editLeaf` sets
  `key_0` of the last part to 1 or back to 0, `editRoot` adds `edit = 1` or `edit = 0` to the root; with one file
  both edit the root. Each call then requests the diagnostics of the root, which are empty. Unit: milliseconds.
- Isolation (`IsolationBenchmark`): `answer.xini` as above, its script run in a worker process under the default
  isolation settings, so the averages include the default recycling of workers. `coldRead` creates the isolation,
  loads, reads `calc.answer` (42) and stops the worker; `secondRead` is the second round trip of a new worker;
  `warmRead` is one round trip to a running worker. Both load the configuration in setup, unmeasured. `aot=managed`
  starts workers from an ahead-of-time cache that setup trains in a private temporary directory; the trial fails if a
  worker starts without it, so these benchmarks need `benchmarks.jar` and not a class directory. `readSixteen` (sum
  456) and `readOne` (36) read a file with `[calc]`, `base = 21` and the keys `v_0` to `v_15`,
  `v_i = ${ self.base + i }`, on a running worker without a cache; `evaluateAll=true` evaluates all sixteen keys in
  the first round. `coldRead` and `secondRead` are single shots, the others averages. Unit: milliseconds.

## Results

| File | Benchmarks and parameters | Command, load average and environment |
| --- | --- | --- |
| `2026-12-17-engine-tooling-provisional.json` | `include`, `script`, `store`, `format` and `lsp` packages, every parameter; one fork, 2 warmup and 3 measurement iterations of 1 s | `java -jar xini-benchmarks/target/benchmarks.jar 'benchmarks\.(include\|script\|store\|format\|lsp)\.' -f 1 -wi 2 -w 1 -i 3 -r 1 -rf json -rff xini-benchmarks/results/2026-12-17-engine-tooling-provisional.json`; load average before `23.39 17.95 15.35`, after `14.29 17.50 15.66`; Intel Core i5-13600K, 20 logical CPUs, 47 GB RAM, JDK 25.0.5.1, Linux 6.18 (WSL2). Provisional: taken while other builds loaded the machine; not a baseline. |
| `2026-12-18-isolation.json` | `isolation` package, every parameter, with the settings of the benchmark | `java -jar xini-benchmarks/target/benchmarks.jar 'benchmarks\.isolation\.' -foe true -rf json -rff xini-benchmarks/results/2026-12-18-isolation.json`; load average before `1.88 10.04 12.76`, after `4.45 7.92 10.60`; Intel Core i5-13600K, 20 logical CPUs, 47 GB RAM, JDK 25.0.5.1, Linux 6.18 (WSL2). |
