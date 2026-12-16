# Run build.clj with babashka

Since 1.13.222, bb bundles `clojure.tools.build.api` and `clojure.tools.deps`
and resolves dependencies without a JVM by default. Adding tools.build to
`bb.edn` overrides the bundled version. Keep application dependencies in
`deps.edn` so build tools stay out of the jar and POM.

## Call a build function

Put `build.clj` at the project root and include `"."` in `:paths` in `bb.edn`.
Expose the functions you need as bb tasks. For example, `bb uber` runs
`build/uber` directly, without shelling out to `clojure -T:build`.

```clojure
{:paths ["."]
 :tasks {uber {:exec-fn build/uber}}}
```

`:exec-fn` passes an options map. A docstring supplies the task description.
Use `:org.babashka/cli` metadata for option parsing, help and shell completions.

## Executable uberjar

For a project with `{:paths ["src"]}` in `deps.edn`, define `-main` in
`src/app/main.clj` with `(ns app.main (:gen-class))`. In `build.clj`, compile
the main namespace before packaging. Setting `:main` only writes the manifest.
`b/compile-clj` starts Java, so this step needs a JVM.

```clojure
(ns build
  (:require [clojure.tools.build.api :as b]))

(def class-dir "target/classes")

(defn uber [_]
  (let [basis (b/create-basis {:project "deps.edn"})]
    (b/delete {:path class-dir})
    (b/copy-dir {:src-dirs ["src"] :target-dir class-dir})
    (b/compile-clj {:basis basis :class-dir class-dir :ns-compile '[app.main]})
    (b/uber {:basis basis :class-dir class-dir
             :uber-file "target/app.jar" :main 'app.main})))
```

Run `bb uber`, then `java -jar target/app.jar` to verify the entry point.

## Library jar and local install

For a library, use the same `build` namespace and `class-dir` above. Expose
`jar {:exec-fn build/jar}` and, for local installation, `install {:exec-fn build/install}`.
Use the project's coordinates, version, source directories and license.
[Clojars checks the license in the POM](https://github.com/clojars/clojars-web/wiki/Pushing#licenses).
The example assumes an MIT-licensed library.

```clojure
(defn jar [_]
  (let [opts {:lib 'io.github.yourname/app :version "0.1.0"
              :basis (b/create-basis {:project "deps.edn"})
              :class-dir class-dir :jar-file "target/app.jar"}]
    (b/delete {:path class-dir})
    (b/write-pom (assoc opts
                        :src-dirs ["src"]
                        :pom-data [[:licenses
                                    [:license [:name "MIT"]
                                     [:url "https://opensource.org/license/mit"]]]]))
    (b/copy-dir {:src-dirs ["src"] :target-dir class-dir})
    (b/jar opts)
    opts))

(defn install [_]
  (b/install (jar nil)))
```

Run `bb jar` to build the jar and POM or `bb install` to also install them
in the local Maven repository. Neither task needs a deployment dependency.

## Publish a library

By convention, we use `bb publish` to deploy a library to Clojars or other
package managers.

For Clojars, add `publish {:exec-fn build/deploy}` to `:tasks` in `bb.edn`
and the `io.github.babashka/deps-deploy` coordinate from [SKILL.md](../SKILL.md)
to `:deps`.

Require `[babashka.deps-deploy :as dd]` in `build.clj`.
When migrating from `slipset/deps-deploy`, replace
`deps-deploy.deps-deploy/deploy` with `dd/deploy`.

```clojure
(defn deploy
  "Publish the library to Clojars"
  {:org.babashka/cli {:spec {:sign {:coerce :boolean :desc "Sign with GPG"}}}}
  [{:keys [sign]}]
  (let [opts (jar nil)]
    (dd/deploy {:artifact (:jar-file opts)
                :pom-file (b/pom-path opts)
                :sign-releases? (boolean sign)})))
```

To support `bb publish --bump`, add `:bump {:coerce :boolean}` to `:spec`.
When the flag is set, update the project's version numbers before calling
`jar`. Read the version inside `jar` so it picks up the change.

`bb publish --help` shows the options. Set `CLOJARS_USERNAME` and use a
deploy token for `CLOJARS_PASSWORD`.
For Maven Central, see the [signing, sources jar and POM requirements](https://github.com/babashka/deps-deploy#maven-central).

See [Babashka 1.13.222](https://blog.michielborkent.nl/babashka-1.13.222.html)
and [Babashka tasks with automatic help and completions](https://blog.michielborkent.nl/babashka-tasks-cli.html).
