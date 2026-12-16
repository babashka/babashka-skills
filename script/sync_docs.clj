(ns sync-docs
  (:require [babashka.cli :as cli]
            [babashka.fs :as fs]
            [babashka.http-client :as http]
            [babashka.process :as p]
            [clojure.edn :as edn]
            [clojure.string :as str]))

(def root (fs/parent (fs/parent (fs/absolutize *file*))))
(def docs-file (fs/file root "docs.edn"))
(def skill-dir (fs/file root "plugins" "babashka" "skills" "babashka"))
(def skill-file (fs/file skill-dir "SKILL.md"))
(def references-dir (fs/file skill-dir "references"))

(def spec
  {:bump {:desc "Pin every library to the latest commit of its default branch first" :coerce :boolean}})

(defn head-sha [repo]
  (-> (p/shell {:out :string} "git" "ls-remote" (str "https://github.com/" repo) "HEAD")
      :out
      (str/split #"\s")
      first))

(defn entry->edn [{:keys [lib repo sha] :as entry}]
  (str "{:lib " (pr-str lib) " :repo " (pr-str repo) " :sha " (pr-str sha) "\n  "
       (str/join " " (for [[k v] (dissoc entry :lib :repo :sha)] (str k " " (pr-str v))))
       "}"))

(defn write-docs-edn [entries]
  (spit docs-file (str "[" (str/join "\n " (map entry->edn entries)) "]\n")))

(defn absolute-links
  "Rewrites relative markdown links in text from file in repo to GitHub URLs at sha."
  [text repo sha file]
  (let [dir (or (some-> (fs/parent file) str) "")]
    (str/replace text #"\]\(([^)\s]+)\)"
                 (fn [[m target]]
                   (if (re-find #"^(https?:|mailto:|#)" target)
                     m
                     (str "](https://github.com/" repo "/blob/" sha "/"
                          (fs/normalize (fs/path dir target)) ")"))))))

(defn drop-source-links [text]
  (str/replace text #"(?m)^<p><sub><a href=\"[^\"]*\">Source</a></sub></p>\n?" ""))

(defn fetch [repo sha file]
  (:body (http/get (str "https://raw.githubusercontent.com/" repo "/" sha "/" file))))

(defn file-reference [{:keys [repo sha files]}]
  (str "Source: https://github.com/" repo "/tree/" sha "\n\n"
       (str/join "\n\n"
                 (for [f files]
                   (str "<!-- " f " -->\n\n"
                        (-> (fetch repo sha f)
                            drop-source-links
                            (absolute-links repo sha f)))))))

(defn artifact-version
  "Returns the :mvn/version of artifact in deps-edn text."
  [deps-edn artifact]
  (or (some-> (re-find (re-pattern (str (java.util.regex.Pattern/quote artifact)
                                        "\\s+\\{:mvn/version\\s+\"([^\"]+)\""))
                       deps-edn)
              second)
      (throw (ex-info (str artifact " is missing from deps.edn") {:babashka/exit 1}))))

(defn class-reference
  "Lists the classes of packages that babashka exposes, with the versions it ships."
  [{:keys [repo sha packages artifacts]}]
  (let [deps-edn (fetch repo sha "deps.edn")
        classes-clj (fetch repo sha "src/babashka/impl/classes.clj")
        classes (->> packages
                     (mapcat (fn [pkg]
                               (re-seq (re-pattern (str (java.util.regex.Pattern/quote pkg) "\\.[\\w.$]+"))
                                       classes-clj)))
                     distinct
                     sort)]
    (str "Source: https://github.com/" repo "/tree/" sha "\n\n"
         (str/join "\n"
                   (for [a artifacts
                         :let [v (artifact-version deps-edn a)]]
                     (str "babashka includes `" a "` " v ". Javadoc: https://javadoc.io/doc/" a "/" v "/")))
         "\n\nInterop works on these classes only:\n\n"
         (str/join "\n" (map #(str "- `" % "`") classes))
         "\n")))

(defn reference [entry]
  (if (:packages entry)
    (class-reference entry)
    (file-reference entry)))

(defn pin-shas [skill entries]
  (reduce (fn [s {:keys [coord sha]}]
            (let [re (re-pattern (str "(" (java.util.regex.Pattern/quote coord) " \\{:git/sha \")[0-9a-f]{40}"))]
              (when-not (re-find re s)
                (throw (ex-info (str coord " with a :git/sha is missing from SKILL.md") {:babashka/exit 1})))
              (str/replace s re (str "$1" sha))))
          skill
          (filter :coord entries)))

(defn -main [& args]
  (let [opts (cli/parse-opts args {:spec spec})
        entries (cond->> (edn/read-string (slurp docs-file))
                  (:bump opts) (mapv #(assoc % :sha (head-sha (:repo %)))))]
    (when (:bump opts) (write-docs-edn entries))
    (fs/delete-tree references-dir)
    (fs/create-dirs references-dir)
    (doseq [{:keys [lib] :as e} entries]
      (spit (fs/file references-dir (str lib ".md")) (reference e))
      (println "Wrote" (str "references/" lib ".md")))
    (spit skill-file (pin-shas (slurp skill-file) entries))))
