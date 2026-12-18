Source: https://github.com/babashka/babashka.sqlite/tree/52efc79f1d35d0b131ecb2938a600b6dfcefdcc3

<!-- README.md -->

# babashka.sqlite

[![Clojars Project](https://img.shields.io/clojars/v/org.babashka/sqlite.svg)](https://clojars.org/org.babashka/sqlite)
[![bb compatible](https://raw.githubusercontent.com/babashka/babashka/master/logo/badge.svg)](https://book.babashka.org#badges)

Use SQLite from babashka through
[babashka.ffi](https://github.com/babashka/babashka/blob/master/doc/ffi.md).

This library requires babashka 1.13.220 or newer, or JDK 25 or newer with
`org.babashka/ffi` as a dependency. On the JVM, start with `--enable-native-access=ALL-UNNAMED`.

Add the library to `bb.edn` or `deps.edn`:

```clojure
{:deps {org.babashka/sqlite {:mvn/version "0.1.0"}}}
```

By default, this library loads the SQLite library that ships with macOS,
Linux, and Windows, so SQLite does not need a separate installation.

To load a specific SQLite version, set the `BABASHKA_SQLITE_NATIVE_LIB`
environment variable or the `babashka.sqlite.native-lib` system property:

```bash
BABASHKA_SQLITE_NATIVE_LIB=/opt/homebrew/opt/sqlite/lib/libsqlite3.dylib bb script.clj
bb -Dbabashka.sqlite.native-lib=/opt/homebrew/opt/sqlite/lib/libsqlite3.dylib script.clj
```

[API.md](https://github.com/babashka/babashka.sqlite/blob/52efc79f1d35d0b131ecb2938a600b6dfcefdcc3/API.md) lists every public var with its arities and docstring.

## Query

```clojure
(require '[babashka.sqlite :as sq])

(sq/query nil "select sqlite_version() v, 1 + 1 sum")
;;=> [{:v "3.43.2", :sum 2}]
```

`query` returns a vector of row maps. Each map uses keywords for its column
names.

Use `nil` for an in-memory database. Use a string file path for a database.

```clojure
(sq/execute! "app.db" "create table if not exists users (name text, age integer)")
(sq/execute! "app.db" ["insert into users values (?, ?), (?, ?)" "rich" 17 "stu" 12])
(sq/query "app.db" ["select * from users where age > ?" 15])
;;=> [{:name "rich", :age 17}]
```

Use `execute!` for statements that do not return rows. It returns
`{:rows-changed n :last-insert-rowid id}`.

`:rows-changed` is the number of rows that the statement changed.
`:last-insert-rowid` is the row ID from the most recent insert on the
connection.

For a statement without parameters, pass SQL as a string. If it has parameters,
use the `[sql & params]` vector form.

SQLite storage classes are converted to Clojure values as follows:

| SQLite storage class | Clojure value |
| --- | --- |
| `INTEGER` | long |
| `REAL` | double |
| `TEXT` | string |
| `BLOB` | byte array |
| `NULL` | `nil` |

Parameters accept the same Clojure types, and booleans. `true` binds as `1`
and `false` as `0`. A query returns them as these longs.

A `TEXT` result or function argument ends at its first NUL character. Cast
the value to `BLOB` to read all of its bytes:

```clojure
(sq/query db "select cast(s as blob) as s from t")
```

### HoneySQL

[HoneySQL](https://github.com/seancorfield/honeysql) builds SQL from Clojure
data. Pass the result of `sql/format` to `query`:

```clojure
(require '[honey.sql :as sql])

(sq/query "app.db"
  (sql/format {:select [:name :age]
               :from [:users]
               :where [:> :age 15]
               :order-by [[:age :desc]]}))
;;=> [{:name "rich", :age 17}]
```

## Connections

A string file path opens and closes a connection for each call. For multiple
operations, keep one connection open:

```clojure
(sq/with-conn [db "app.db"]
  (sq/execute! db "create table if not exists events (at text, what text)")
  (sq/execute! db ["insert into events values (?, ?)" "2026-08-22" "ship"])
  (sq/query db "select * from events"))
```

Each connection has a five-second busy timeout. A concurrent writer waits
for the lock during this period instead of immediately returning
`SQLITE_BUSY`.

Instead of building the SQL string with `str`, pass values as `?` parameters:

```clojure
;; instead of
(sq/query db (str "select * from events where what = '" what "'"))
;; write
(sq/query db ["select * from events where what = ?" what])
```

A connection from `open` or `with-conn` prepares each SQL string once and
reuses the statement. It keeps up to 128 statements and finalizes the least
recently used one to make room. A SQL string built with `str` for each value
is prepared again on every call.

Pass options to `with-conn` as the third binding element. The option
`{:read-only true}` opens an existing database without write access:

```clojure
(sq/with-conn [db "app.db" {:read-only true}]
  (sq/query db "select * from events"))
```

### Pragmas

Run `pragma` statements after opening to set per-connection options:

```clojure
(sq/with-conn [db "app.db"]
  (sq/execute! db "pragma foreign_keys = on")
  (sq/execute! db ["insert into events values (?, ?)" "2026-08-22" "ship"]))
```

A string path opens a new connection for each call. Set per-connection
pragmas such as `foreign_keys` inside `with-conn`.

## Thread safety

Use a connection from one thread at a time. Open one connection for each
thread, or pass a string file path to `query` or `execute!`.

## Transactions

`with-transaction` starts an immediate transaction and evaluates its body.
It commits the transaction when the body returns. It rolls back the
transaction when the body throws.

Use one transaction for a batch of inserts:

```clojure
(sq/with-conn [db "app.db"]
  (sq/with-transaction db
    (doseq [i (range 1000)]
      (sq/execute! db ["insert into events values (?, ?)" (str "day-" i) "tick"]))))
```

## Clojure functions in SQL

`create-function!` registers a Clojure function on a connection. SQL can
then call the function by its registered name.

```clojure
(sq/with-conn [db nil]
  (sq/create-function! db "initials"
    (fn [s] (apply str (map first (clojure.string/split s #" ")))))
  (sq/query db ["select initials(?) i" "gerald jay sussman"]))
;;=> [{:i "gjs"}]
```

The function receives Clojure values and returns a value to SQL. If you omit
the argument count, the function accepts any number of arguments.

Pass an argument count to require a fixed number. Pass
`{:deterministic true}` if the function always returns the same result for the
same arguments. SQLite can then cache or optimize calls. An exception from
the function becomes a SQL error.

`create-aggregate!` registers a reduce-style aggregate. You can use the
aggregate with `GROUP BY`.

```clojure
(sq/with-conn [db nil]
  (sq/execute! db "create table m (grp text, v integer)")
  (sq/execute! db ["insert into m values (?,?), (?,?), (?,?)" "a" 2 "a" 3 "b" 5])
  (sq/create-aggregate! db "product"
    {:init 1
     :step (fn [acc v] (* acc v))})
  (sq/query db "select grp, product(v) p from m group by grp order by grp"))
;;=> [{:grp "a", :p 6} {:grp "b", :p 5}]
```

The aggregate specification has these keys:

- `:init` is the initial accumulator value.
- `:step` receives the accumulator and the values from one row.
- `:finish` converts the final accumulator to the SQL result. Its default is
  `identity`.

Pass an argument count before the specification to require a fixed number of
arguments. Set `:deterministic true` if the aggregate always returns the same
result for the same arguments.

For zero rows, `:finish` receives the `:init` value. The aggregate keeps
separate state for each group.

## Interrupting a query

Call `(sq/interrupt! db)` from another thread to interrupt a query. The
interrupted query throws an exception.

## Errors

Read the extended result code of a failed SQLite call from `:code` in the
`ex-data` of the exception, and its name from `:code-name`:

```clojure
(try
  (sq/execute! db "insert into u values (1)")
  (catch clojure.lang.ExceptionInfo e
    (select-keys (ex-data e) [:code :code-name])))
;;=> {:code 2067, :code-name "SQLITE_CONSTRAINT_UNIQUE"}
```

## FAQ

### Should I use this library or the pod?

Use this library to call SQLite directly within the babashka process. The
[pod-babashka-go-sqlite3](https://github.com/babashka/pod-babashka-go-sqlite3)
pod runs in a separate process and communicates over stdio for each call and
result.

With a native babashka build, this library is about 3 times faster than the pod
for large result sets and 5 to 10 times faster for single-row queries and inserts.

Use the pod if your babashka build does not include `babashka.ffi`.

## Test

Run the tests:

```bash
bb test
```

## License

Copyright (c) 2026 Michiel Borkent

Distributed under the MIT License. See LICENSE.


<!-- API.md -->

# Table of contents
-  [`babashka.sqlite`](#babashka.sqlite)  - Use SQLite from babashka through babashka.ffi.
    -  [`close!`](#babashka.sqlite/close!) - Closes conn and releases its prepared statements and registered functions.
    -  [`create-aggregate!`](#babashka.sqlite/create-aggregate!) - Registers a reduce-style aggregate on conn.
    -  [`create-function!`](#babashka.sqlite/create-function!) - Registers f on conn as a SQL function.
    -  [`execute!`](#babashka.sqlite/execute!) - Runs a statement and returns {:rows-changed n :last-insert-rowid id}.
    -  [`interrupt!`](#babashka.sqlite/interrupt!) - Interrupts the running query on conn.
    -  [`open`](#babashka.sqlite/open) - Opens a connection to the database file at path, or to a new in-memory database if path is nil.
    -  [`query`](#babashka.sqlite/query) - Runs a query and returns a vector of maps.
    -  [`version`](#babashka.sqlite/version) - Returns the SQLite library version.
    -  [`with-conn`](#babashka.sqlite/with-conn) - Opens a connection to path for body and closes it after body finishes.
    -  [`with-transaction`](#babashka.sqlite/with-transaction) - Evaluates body in an immediate transaction on conn.

-----
# <a name="babashka.sqlite">babashka.sqlite</a>


Use SQLite from babashka through babashka.ffi. Pass SQL as a string or
as a [sql & params] vector:

    (require '[babashka.sqlite :as sq])
    (sq/query "app.db" ["select * from users where name = ?" "rich"])

A string file path opens and closes a connection for each call. nil uses an
in-memory database. Keep one connection open for multiple operations:

    (sq/with-conn [db "app.db"]
      (sq/execute! db "create table t (i integer, s text)")
      (sq/query db "select * from t"))

query returns a vector of row maps with keyword column names. Result values
use longs, doubles, strings, byte arrays, and nil for the corresponding
SQLite storage classes.




## <a name="babashka.sqlite/close!">`close!`</a>
``` clojure
(close! conn)
```
Function.

Closes conn and releases its prepared statements and registered functions.
Returns nil.

## <a name="babashka.sqlite/create-aggregate!">`create-aggregate!`</a>
``` clojure
(create-aggregate! conn name spec)
(create-aggregate! conn name nargs spec)
```
Function.

Registers a reduce-style aggregate on conn. SQL calls the aggregate by name.
Returns conn.

    (create-aggregate! conn "product"
      {:init 1
       :step (fn [acc v] (* acc v))})

:init is the initial accumulator value. :step receives the accumulator and
the values from one row. It returns the next accumulator. :finish converts
the final accumulator to the SQL result. Its default is identity.

For zero rows, the :finish function receives the :init value. Pass the
required argument count before spec. If you omit the count, the aggregate
accepts any number of arguments. :deterministic has the same meaning as in
create-function!.

The aggregate keeps separate state for each group. An exception from :step
or :finish becomes a SQL error.

## <a name="babashka.sqlite/create-function!">`create-function!`</a>
``` clojure
(create-function! conn name f)
(create-function! conn name f opts)
(create-function! conn name nargs f)
(create-function! conn name nargs f opts)
```
Function.

Registers f on conn as a SQL function. SQL calls the function by name.
Returns conn.

f receives longs, doubles, strings, byte arrays, and nil. It can return these
values or a boolean. An exception from f becomes a SQL error.

Pass nargs before f to require a fixed argument count. If you omit nargs,
the function accepts any number of arguments.

opts is a map of options, or nil if absent.
:deterministic declares that f always returns the same result for the same
arguments. SQLite can then cache or optimize calls.

The registration lasts until close! closes conn.

## <a name="babashka.sqlite/execute!">`execute!`</a>
``` clojure
(execute! db q)
```
Function.

Runs a statement and returns {:rows-changed n :last-insert-rowid id}.

:rows-changed is the number of rows that the statement changed.
:last-insert-rowid is the row ID from the most recent insert on the
connection. db and q accept the same values as query.
Throws the same ex-info as query.

## <a name="babashka.sqlite/interrupt!">`interrupt!`</a>
``` clojure
(interrupt! conn)
```
Function.

Interrupts the running query on conn. Call this function from another
thread.
The interrupted query throws an ex-info with :code 9.
Returns nil.

## <a name="babashka.sqlite/open">`open`</a>
``` clojure
(open path)
(open path opts)
```
Function.

Opens a connection to the database file at path, or to a new in-memory
database if path is nil.
Creates the file if it does not exist.
Returns a connection for query, execute!, create-function!,
create-aggregate!, interrupt! and close!.

Use the connection from one thread at a time.
The connection waits up to five seconds for a lock.
It reuses the prepared statements of up to 128 SQL strings.

opts is a map of options, or nil if absent.
:read-only opens an existing database without write access.
:flags sets raw SQLITE_OPEN_* flags instead of :read-only.

## <a name="babashka.sqlite/query">`query`</a>
``` clojure
(query db q)
```
Function.

Runs a query and returns a vector of maps. Each map is one result row.
Column names are keywords. SQL NULL values become nil.

db can be a connection from open, a database file path, or nil. q can be a
SQL string or a vector. The vector starts with SQL. Each ? in SQL uses the
next value in the vector. A file path or nil opens and closes a connection
for this call.

Throws an ex-info if SQLite reports an error.
Its data holds the extended result code in :code and its name in
:code-name.

## <a name="babashka.sqlite/version">`version`</a>
``` clojure
(version)
```
Function.

Returns the SQLite library version.

## <a name="babashka.sqlite/with-conn">`with-conn`</a>
``` clojure
(with-conn [sym path] & body)
(with-conn [sym path opts] & body)
```
Macro.

Opens a connection to path for body and closes it after body finishes.
Returns the result of body.
path is a database file path, or nil for an in-memory database.
opts is passed to open.

    (with-conn [db "app.db" {:read-only true}]
      (query db "select * from users"))

## <a name="babashka.sqlite/with-transaction">`with-transaction`</a>
``` clojure
(with-transaction conn & body)
```
Macro.

Evaluates body in an immediate transaction on conn.
Commits if body returns, and returns its result.
Rolls back if body throws.

An immediate transaction takes the write lock before body starts. The
transaction owns conn until body finishes. All statements in body must use
conn.
