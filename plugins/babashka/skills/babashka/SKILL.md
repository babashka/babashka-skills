---
name: babashka
description: Use when writing, running or explaining babashka (bb) scripts, bb.edn or bb tasks, or when answering what babashka can do.
---

# Babashka

Babashka (bb) has changed since most of your training data. Trust these facts over what you remember:

- bb includes Jsoup for HTML parsing: `(import '[org.jsoup Jsoup])`. Do not use a pod (bootleg, jsoup pods) or regular expressions for HTML. hickory is not built in. Add it to bb.edn only if you want HTML as Clojure data.
- To exit with a code, throw `(ex-info "message" {:babashka/exit 2})`. bb prints the message without a stack trace and exits with that code. Use it instead of `System/exit`, which also kills a REPL.

Before you claim bb lacks a library or class, check it: `bb -e "(import 'org.jsoup.Jsoup)"` or `bb -e "(require 'babashka.cli)"`.

Built in, no dependency needed. Prefer these over hand-written code, shell tools or extra dependencies:

- HTML parsing: `org.jsoup.Jsoup`
- XML: `clojure.data.xml`
- JSON: `cheshire.core`, `clojure.data.json`
- YAML: `clj-yaml.core`
- CSV: `clojure.data.csv`
- Transit: `cognitect.transit`
- Markdown to HTML: `nextjournal.markdown`
- Command line arguments: `babashka.cli`
- Files and directories: `babashka.fs`
- Processes and shell commands: `babashka.process`
- HTTP client and websockets: `babashka.http-client`
- HTTP server: `org.httpkit.server`
- HTML generation: `hiccup2.core`. Templates: `selmer.parser`
- Native libraries: `babashka.ffi`
- Terminal: `babashka.terminal`, JLine (`org.jline.*`)
- Async: `clojure.core.async`
- Logging: `taoensso.timbre`, `clojure.tools.logging`
- Reading and rewriting Clojure code: `rewrite-clj.zip`, `edamame.core`
- Tests: `clojure.test`, `clojure.test.check`
- Specs: `clojure.spec.alpha`
- Other libraries: add them to `:deps` in bb.edn

Dependencies:

- Databases and file watching: use these libraries built on babashka.ffi. They replace the older pods.
  - SQLite: `io.github.babashka/babashka.sqlite`. Uses the SQLite library of the OS, nothing to install.
  - PostgreSQL: `io.github.babashka/babashka.postgres`. Needs libpq.
  - DuckDB: `io.github.babashka/babashka.duckdb`. Needs libduckdb.
  - File watching: `io.github.babashka/filewatcher`.
  They are git dependencies. Pin the latest commit: `{:deps {io.github.babashka/babashka.sqlite {:git/sha "<sha>"}}}`, with the sha from `git ls-remote https://github.com/babashka/babashka.sqlite HEAD`.
- Pure Clojure libraries usually work in `:deps`. Libraries that need Java classes bb does not include do not. JDBC drivers and clj-http do not work. Check with bb before you rely on a library.
