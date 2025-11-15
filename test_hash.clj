(require '[splitbro.middleware :as middleware])
(println "Testing password hash...")
(try
  (let [hash (middleware/hash-password "test123")]
    (println "Hash successful:" hash))
  (catch Exception e
    (println "Hash failed:" (.getMessage e))
    (println "Stack trace:" (clojure.stacktrace/print-stack-trace e))))
