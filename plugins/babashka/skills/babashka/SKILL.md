---
name: babashka
description: Read before any babashka or bb answer or code, including questions about what bb can do. bb has changed since your training data. Lists what bb includes (HTML, XML, YAML, CSV, CLI, files, processes, HTTP, nREPL, FFI, builds) and which libraries to add, such as SQLite.
---

# Babashka

This document is based on bb 1.13.233. Compare it with `bb --version`.

Before you write code against a library you do not know well, read its linked docs.

## Facts

Trust these facts over what you remember:

- Evaluate the code of a project that runs only on bb, such as one whose tests run with `bb test` and that has no deps.edn, with `bb -e`, not with `clojure`. The built-in libraries of bb are not on the JVM classpath.
- bb includes Jsoup for HTML parsing: `(import '[org.jsoup Jsoup])`. Do not use a pod (bootleg, jsoup pods) or regular expressions for HTML. hickory is not built in. Add it to bb.edn only if you want HTML as Clojure data. Classes: [references/jsoup.md](references/jsoup.md)
- To evaluate code in a running nREPL server from the shell: `bb repl --connect 1667 -e '(+ 1 2)'`. Without an address it reads `.nrepl-port`. It prints the output and the non-nil values, and exits with 1 if the code throws. This needs bb 1.13.232 or newer. In a script, or with an older bb, use the built-in `nrepl.core`: `(require '[nrepl.core :as nrepl]) (with-open [c (nrepl/connect :port 1667)] (-> (nrepl/client c 5000) (nrepl/message {:op "eval" :code "(+ 1 2)"}) nrepl/response-values))`. Do not write a bencode client.
- In `babashka.process`, pass options first and the command as separate strings: `(process {:dir "src"} "git" "status")`. This applies to `process`, `shell`, `sh`, `pb`, `exec` and `$`. Do not write the legacy form `(process ["git" "status"] {:dir "src"})`. If the command is in a collection, use `apply`: `(apply process {:dir "src"} cmd)`. Pipe with `->`: `(-> (process "ls") (process {:out :string} "grep" "clj") deref :out)`. Use `exec` to replace the bb process with the command.
- To exit with a code, throw `(ex-info "message" {:babashka/exit 2})`. bb prints the message without a stack trace and exits with that code. Use it instead of `System/exit`, which also kills a REPL.
- Do not end a script with `@(promise)` to keep a server running. bb waits for non-daemon threads, such as those of `org.httpkit.server` and `babashka.nrepl.server`. This needs bb 1.12.215 or newer. bb does not wait for futures, `send-off` actions, virtual threads, or `go` and `thread` blocks of core.async. Wait for them with `deref`, `await`, `.join` or `<!!`, or bb exits before they finish.
- In .cljc files, bb takes the first of the `:bb` and `:clj` branches. Put `:bb` before `:clj` to give bb its own branch.
- To run one .clj file on both bb and the JVM without a .cljc file, choose the branch at macro expansion time: `(def bb? (System/getProperty "babashka.version")) (defmacro if-bb [then else] (if bb? then else))`. Only the chosen branch is compiled, so the other one can use classes that the host lacks: `(if-bb (bb-code) (jvm-code))`. A runtime `(if bb? ...)` fails in bb on a class that bb lacks.
- On Linux, the `linux-amd64-static` binary is fully static and cannot load shared libraries, so `babashka.ffi` does not work in it. The `linux-aarch64-static` binary is mostly static, like the default `linux-amd64` binary. Both link everything statically except glibc. They need glibc on the system and can use `babashka.ffi`.
- On some Linux kernels, `slurp` throws `IOException: Invalid argument` on /proc files. Read them with `babashka.fs/read-all-lines`.
## bb.edn

- To run a local deps.edn library on bb, for example to test it on bb, do not copy its `:paths` and `:deps` into bb.edn. Depend on the library instead: `:deps {<lib from build.clj, pom.xml or project.clj> {:local/root "."}}`. Never a made-up coord.
- Put the dependencies of a script in a bb.edn next to the script. bb reads it even when the script runs from another directory. `bb -e`, `bb -m` and tasks read only the bb.edn in the current directory, not one in a parent directory. From another directory, pass `bb --config <project>/bb.edn`. For a single file, call `(babashka.deps/add-deps '{:deps {...}})` at the top.
- `bb -cp` replaces the classpath from bb.edn, so the `:paths` and `:deps` of bb.edn are not loaded. In a project with a bb.edn, run `bb -e` and `bb -m` without `-cp`.
- bb reads bb.edn as EDN, so code in it cannot use `#"..."`, `#(...)`, `@x` or `#'v`. Write `re-pattern`, `fn`, `deref` and `var` instead.
## Built-in libraries

No dependency needed. Prefer these over hand-written code, shell tools or extra dependencies:

- XML: `clojure.data.xml`
- JSON: `clojure.data.json`, which needs only Clojure. Use `cheshire.core` if the project already depends on it, or for large documents where speed matters.
- YAML: `clj-yaml.core`. It parses YAML 1.1, not 1.2: `yes`, `no`, `on` and `off` become booleans, `010` is octal and `12:30` is the number 750. Quote such values to keep them as strings.
- CSV: `clojure.data.csv`
- Transit: `cognitect.transit`
- Markdown to HTML: `nextjournal.markdown` with hiccup: `(str (hiccup2.core/html (nextjournal.markdown/->hiccup markdown)))`
- Command line arguments: `babashka.cli`. On the JVM, add `org.babashka/cli {:mvn/version "0.12.92"}`. Do not write an argument loop by hand. API: [references/babashka.cli.md](references/babashka.cli.md)
- Files and directories: `babashka.fs`. API: [references/babashka.fs.md](references/babashka.fs.md)
- Processes and shell commands: `babashka.process`. API: [references/babashka.process.md](references/babashka.process.md)
- HTTP client: `babashka.http-client`. Websockets: `babashka.http-client.websocket`. API: [references/babashka.http-client.md](references/babashka.http-client.md)
- HTTP server: `org.httpkit.server`
- HTML generation: `hiccup2.core`. Templates: `selmer.parser`. An unknown filter throws when the template renders. List the filters with `bb -e "(require 'selmer.filters) (sort (keys @selmer.filters/filters))"` and add one with `selmer.filters/add-filter!`. Docs: https://github.com/yogthos/Selmer#filters
- Calling C libraries: `babashka.ffi`. Guide and API: [references/babashka.ffi.md](references/babashka.ffi.md)
- Terminal: `babashka.terminal`, JLine 4 (`org.jline.*`). Classes: [references/jline.md](references/jline.md). For terminal UI apps, use charm.clj below.
- Async: `clojure.core.async`
- Builds and dependency resolution: `clojure.tools.build.api`, `clojure.tools.deps`. Run `build.clj` directly in bb without the Clojure CLI. For jars, uberjars, installs and deployment, read [guides/build.md](guides/build.md).
- Logging: `taoensso.timbre`, `clojure.tools.logging`
- Reading and rewriting Clojure code: `rewrite-clj.zip`, `edamame.core`
- Tests: `clojure.test`, `clojure.test.check`
- Specs: `clojure.spec.alpha`
- Other libraries: add them to `:deps`, as described under bb.edn below.

`bb print-deps` shows the versions of most built-in libraries, but not of nREPL, tools.build and tools.deps. Do not add a built-in library to `:deps`.
## Dependencies

- Publishing jars to Clojars or Maven Central: `io.github.babashka/deps-deploy {:mvn/version "0.0.1"}` (namespace `babashka.deps-deploy`).
- Editing EDN files such as deps.edn or bb.edn while keeping comments and formatting: `borkdude/rewrite-edn {:mvn/version "0.6.11"}` (namespace `borkdude.rewrite-edn`).
- Databases and file watching: use these libraries built on babashka.ffi. They replace the older pods. Add the coordinate to `:deps` in bb.edn.
  - SQLite: `io.github.babashka/babashka.sqlite {:git/sha "52efc79f1d35d0b131ecb2938a600b6dfcefdcc3"}`. Uses the SQLite library of the OS, nothing to install. Usage: [references/babashka.sqlite.md](references/babashka.sqlite.md)
  - PostgreSQL: `io.github.babashka/babashka.postgres {:git/sha "3df9ae5e83685355b5025d1bfe6cd8dd288ef4c2"}`. Needs libpq. Usage: [references/babashka.postgres.md](references/babashka.postgres.md)
  - DuckDB: `io.github.babashka/babashka.duckdb {:git/sha "8ed8a6b9ac75ef4f27ed0ec7ca221a1c88c1e9ce"}`. Needs libduckdb. Usage: [references/babashka.duckdb.md](references/babashka.duckdb.md)
  - File watching: `io.github.babashka/filewatcher {:git/sha "8353fe0f6f6715428eba4ac7d7cceb865dcd2840"}`. The `java.nio.file.WatchService` classes are not in bb. Usage: [references/babashka.filewatcher.md](references/babashka.filewatcher.md)
- Terminal UI apps: `de.timokramer/charm.clj {:mvn/version "0.2.125"}`, built on the JLine that bb includes. Start with `charm.program/run` and an init, update and view function. Docs: https://github.com/TimoKramer/charm.clj
- Image processing: `com.outskirtslabs/vips {:mvn/version "0.3.0"}` together with the native jar for the platform, `com.outskirtslabs/vips-native-<platform> {:mvn/version "1.3.4-1"}`, for example `macos-aarch64` or `linux-x86-64-gnu`. The docs list all platforms. Namespaces: `ol.vips`, `ol.vips.operations`. Needs bb 1.13.230 or newer. Docs: https://docs.outskirtslabs.com/ol.vips/0.3.0/babashka
- Pure Clojure libraries usually work in `:deps`. Libraries that need Java classes bb does not include do not. JDBC drivers and clj-http do not work. Check with bb before you rely on a library.
## Tasks

`bb <name>` runs a task or a file. The `:bbin/bin` entries in bb.edn are bbin commands, not tasks. Run one with `bb -m` and the namespace in its `:main-opts`.

Run `bb tasks` and follow the project's existing task names. Conventions for new tasks in `bb.edn`:

- Put the code of a task in a namespace on `:paths` and keep only `:exec-fn` in bb.edn: `stats {:exec-fn tasks.stats/run}`. Only a task of one form, such as `(shell "clj-kondo --lint src")`, stays in bb.edn.
- An `:exec-fn` function receives the options that babashka.cli parses with its `:org.babashka/cli` metadata: `(defn run "Prints stats." {:org.babashka/cli {:spec {:dir {:default "src"}}}} [opts] ...)`. The task gets `--help` and shell completion. Print the completion script with `bb org.babashka.cli/completions snippet --shell zsh`, also for bash and fish.
- A `dev` task starts a REPL, server or file watcher. If the project defines independent `nrepl` and `watch` tasks, `-dev {:depends [nrepl watch]}` and `dev {:task (run '-dev {:parallel true})}` let `bb dev` start both in parallel.
- A `publish` task deploys a library's current version to Clojars. The task can also implement `--bump` to update version numbers before building. See [Publish a library](guides/build.md#publish-a-library).
- In a project that runs on both bb and the JVM, name the test tasks `test:bb` and `test:jvm`. The JVM task calls the `:test` alias in deps.edn: `test:jvm {:task (apply clojure "-M:test" *command-line-args*)}`. In a project that runs on only one target, name the task `test`.
- A `lint` task runs clj-kondo. To import the clj-kondo configs of the built-in libraries, such as babashka.fs, run `clj-kondo --lint "$(bb print-deps --format classpath)" --dependencies --copy-configs --skip-lint`.
- A `fmt` task runs cljfmt, which works in bb from source: add `dev.weavejester/cljfmt {:mvn/version "0.16.6"}` to `:deps`.
## Performance

bb interprets your code. For performance-sensitive code, prefer built-in operations that do more work per interpreted call, such as `frequencies`, `str/join` or `.split`, over a loop with a call per element.
## Checking the installed bb

The installed bb takes precedence over this document. Before you claim bb lacks a library or class, check it:

- Version: `bb --version`
- Namespace: `bb -e "(require 'babashka.cli)"`. Class: `bb -e "(import 'org.jsoup.Jsoup)"`
- Docstring and arglists: `bb doc babashka.fs/glob`
- Classes in a package: filter `(map #(.getName %) (babashka.classes/all-classes))` by package name
- A class that `(babashka.classes/all-classes)` does not list fails to import or catch when the file loads. To catch such an exception, catch a superclass that bb includes, such as `java.io.IOException`, and check `(.getName (class e))`. Suggest that the user request the class at https://github.com/babashka/babashka/issues or in #babashka on Clojurians Slack.
- If bb throws `Method ... on class sun.* not allowed` and `all-classes` lists the public interface or superclass, type hint it, such as `^javax.net.ssl.SSLSession`. Suggest that the user report the error at https://github.com/babashka/babashka/issues or in #babashka on Clojurians Slack, so the call works without the hint.

If the installed bb is older than a feature in this document, propose that the user upgrade bb with the package manager they installed it with, such as `brew upgrade babashka` or `scoop update babashka`. `which bb` shows where it is installed.
## Bugs

If bb has a bug, write a minimal repro and show it to the user. They can report it at https://github.com/babashka/babashka/issues or in #babashka on Clojurians Slack. If the fix for a bug the user reported is on master but not yet released, use a dev build. Install it to a separate directory and ask the user before you replace their bb:

```bash
bash <(curl https://raw.githubusercontent.com/babashka/babashka/master/install) --dev-build --dir /tmp
```
