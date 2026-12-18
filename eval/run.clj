(ns run
  (:require [babashka.cli :as cli]
            [babashka.fs :as fs]
            [babashka.process :as p]
            [cheshire.core :as json]
            [clojure.string :as str]))

(def here (fs/parent (fs/absolutize *file*)))
(def plugin-dir (str (fs/normalize (fs/path here ".." "plugins" "babashka"))))

(def spec
  {:label {:desc "Name of the run, used as directory under eval/runs" :default "run"}
   :n {:desc "Runs per case" :coerce :long :default 3}
   :model {:desc "Model alias, e.g. sonnet or haiku. Defaults to the CLI default."}
   :skill {:desc "Install the babashka plugin for the runs" :coerce :boolean}
   :cases {:desc "Cases file in eval/" :default "cases.edn"}
   :only {:desc "Run only the case with this id"}
   :regrade {:desc "Grade saved runs again without running Claude" :coerce :boolean}})

(defn grade [{:keys [pass ok fail]} text]
  (let [hit? (fn [res] (some #(re-find % text) res))]
    (cond (hit? fail) :fail
          (hit? pass) :pass
          (hit? ok) :ok
          :else :other)))

(defn tool-uses [events]
  (for [e events
        :when (= "assistant" (:type e))
        c (get-in e [:message :content])
        :when (= "tool_use" (:type c))]
    c))

(defn claude! [opts {:keys [prompt tools]} dir]
  (let [cmd (cond-> ["claude" "-p" prompt "--output-format" "stream-json" "--verbose"
                     "--no-session-persistence" "--setting-sources" "project"]
              (:model opts) (into ["--model" (:model opts)])
              (:skill opts) (into ["--plugin-dir" plugin-dir])
              (false? tools) (into ["--tools" (if (:skill opts) "Skill" "")])
              (not (false? tools)) (into ["--permission-mode" "acceptEdits"
                                          "--allowedTools" "Write" "Edit" "Read" "Skill"
                                          "Bash(bb *)" "Bash(git ls-remote *)"]))
        res (apply p/shell {:dir (str dir) :out :string :err :string :continue true :in ""} cmd)
        events (keep #(try (json/parse-string % true) (catch Exception _ nil))
                     (str/split-lines (:out res)))
        result (or (some #(when (= "result" (:type %)) (:result %)) events) (:out res))
        uses (tool-uses events)]
    (spit (str (fs/file dir "bash.txt"))
          (str/join "\n---\n" (for [c uses :when (= "Bash" (:name c))] (get-in c [:input :command]))))
    (spit (str (fs/file dir "skills.txt"))
          (str/join "\n" (for [c uses :when (= "Skill" (:name c))] (pr-str (:input c)))))
    (spit (str (fs/file dir "result.txt")) result)))

(defn read-file [dir f]
  (let [f (fs/file dir f)]
    (if (fs/exists? f) (slurp (str f)) "")))

(defn probed? [dir]
  (boolean (re-find #"bb (help|describe|-h\b|--help)|all-classes|all-ns|\(import |\(require "
                    (read-file dir "bash.txt"))))

(defn run-one [opts {:keys [id] :as c} i]
  (let [dir (fs/file here "runs" (:label opts) (str (name id) "-" i))]
    (when-not (:regrade opts)
      (fs/delete-tree dir)
      (let [work (fs/create-temp-dir {:prefix "bb-eval-"})]
        (doseq [[path content] (:files c)
                :let [f (fs/file work path)]]
          (fs/create-dirs (fs/parent f))
          (spit f content))
        (claude! opts c work)
        (fs/copy-tree work dir)
        (fs/delete-tree work)))
    (let [code (if-let [f (:grade-file c)]
                 (read-file dir f)
                 (str/join "\n" (for [f (fs/glob dir "**.{clj,bb,edn}")
                                      :let [content (slurp (str f))]
                                      :when (not= content (get (:files c) (str (fs/relativize dir f))))]
                                  content)))]
      {:id id
       :i i
       :grade (grade c (if (str/blank? code) (read-file dir "result.txt") code))
       :probed (probed? dir)
       :skill (not (str/blank? (read-file dir "skills.txt")))})))

(defn summary [results]
  (doseq [[id rs] (group-by :id results)]
    (println (format "%-14s %-22s probed %d/%d  skill %d/%d"
                     (name id) (str/join " " (map (comp name :grade) rs))
                     (count (filter :probed rs)) (count rs)
                     (count (filter :skill rs)) (count rs))))
  (let [freqs (frequencies (map :grade results))]
    (println (format "pass %d/%d" (get freqs :pass 0) (count results)))))

(defn -main [& args]
  (let [opts (cli/parse-opts args {:spec spec})]
    (if (:help opts)
      (println (cli/format-opts {:spec spec}))
      (let [cases (cond->> (read-string (slurp (str (fs/file here (:cases opts)))))
                    (:only opts) (filter #(= (:only opts) (name (:id %)))))
            jobs (for [c cases i (range (:n opts))] [c i])
            results (->> jobs
                         (partition-all 5)
                         (mapcat (fn [batch]
                                   (mapv deref (mapv (fn [[c i]] (future (run-one opts c i))) batch))))
                         vec)]
        (fs/create-dirs (fs/file here "runs" (:label opts)))
        (spit (str (fs/file here "runs" (:label opts) "results.edn")) (pr-str results))
        (summary results)))))
