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

(defn entry->edn [entry]
  (pr-str entry))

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

(defn pin [skill coord key value]
  (let [re (re-pattern (str "(" (java.util.regex.Pattern/quote coord) " \\{" key " \")[^\"]+"))]
    (when-not (re-find re skill)
      (throw (ex-info (str coord " with " key " is missing from SKILL.md") {:babashka/exit 1})))
    (str/replace skill re (str "$1" value))))

(defn latest-version
  "Returns the latest release of the Maven artifact mvn, from Clojars or Maven Central."
  [mvn]
  (let [[group artifact] (str/split mvn #"/")
        path (str (str/replace group "." "/") "/" artifact "/maven-metadata.xml")]
    (or (some (fn [repo]
                (let [{:keys [status body]} (http/get (str repo path) {:throw false})]
                  (when (= 200 status)
                    (second (re-find #"<release>([^<]+)</release>" body)))))
              ["https://repo.clojars.org/" "https://repo1.maven.org/maven2/"])
        (throw (ex-info (str "No release found for " mvn) {:babashka/exit 1})))))

(defn latest-bb-release
  "Returns the version of the latest babashka release tag, such as 1.13.232."
  []
  (->> (p/shell {:out :string} "git" "ls-remote" "--tags" "--refs" "https://github.com/babashka/babashka")
       :out
       (re-seq #"refs/tags/v(\d+)\.(\d+)\.(\d+)\n")
       (map (fn [[_ & parts]] (mapv parse-long parts)))
       sort
       last
       (str/join ".")))

(defn pin-bb
  "Returns skill with the bb version it is based on set to version."
  [skill version]
  (let [re #"(based on bb )\d+(?:\.\d+)+"]
    (when-not (re-find re skill)
      (throw (ex-info "The bb version is missing from SKILL.md" {:babashka/exit 1})))
    (str/replace skill re (str "$1" version))))

(defn -main [& args]
  (let [opts (cli/parse-opts args {:spec spec})
        entries (cond->> (edn/read-string (slurp docs-file))
                  (:bump opts) (mapv #(cond-> % (:repo %) (assoc :sha (head-sha (:repo %))))))
        skill (cond-> (slurp skill-file)
                true (as-> s (reduce (fn [s {:keys [coord sha]}] (pin s coord ":git/sha" sha))
                                     s (filter #(and (:coord %) (:sha %)) entries)))
                (:bump opts) (as-> s (reduce (fn [s {:keys [coord mvn]}] (pin s coord ":mvn/version" (latest-version mvn)))
                                             s (filter :mvn entries)))
                (:bump opts) (pin-bb (latest-bb-release)))]
    (when (:bump opts) (write-docs-edn entries))
    (fs/delete-tree references-dir)
    (fs/create-dirs references-dir)
    (doseq [{:keys [lib] :as e} entries
            :when (or (:files e) (:packages e))]
      (spit (fs/file references-dir (str lib ".md")) (reference e))
      (println "Wrote" (str "references/" lib ".md")))
    (spit skill-file skill)))
