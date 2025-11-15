(defproject splitbro "0.1.0-SNAPSHOT"
  :description "Splitbro expense splitting application"
  :url "http://example.com/FIXME"
  :license {:name "EPL-2.0 OR GPL-2.0-or-later WITH Classpath-exception-2.0"
            :url "https://www.eclipse.org/legal/epl-2.0/"}

  :dependencies [[org.clojure/clojure "1.11.1"]
                 [ring/ring "1.11.0"]
                 [ring/ring-defaults "0.3.4"]
                 [ring/ring-json "0.5.1"]
                 [compojure/compojure "1.7.0"]
                 [http-kit/http-kit "2.7.0"]
                 [com.github.seancorfield/next.jdbc "1.3.939"]
                 [org.xerial/sqlite-jdbc "3.45.1.0"]
                 [buddy/buddy-auth "3.0.323"]
                 [buddy/buddy-hashers "2.0.167"]
                 [buddy/buddy-sign "3.4.1"]
                 [cheshire/cheshire "5.13.0"]
                 [metosin/reitit "0.7.0-alpha7"]
                 [metosin/muuntaja "0.6.8"]
                 [clojure.java-time/clojure.java-time "1.4.2"]
                 [aero/aero "1.1.6"]
                 [com.brunobonacci/mulog "0.9.0"]
                 [metosin/malli "0.13.0"]
                 [ring/ring-mock "0.4.0"]
                 [cider/cider-nrepl "0.28.5"]
                 [nrepl/nrepl "0.8.3"]]

  :source-paths ["src"]
  :resource-paths ["resources"]
  :test-paths ["test"]
  :target-path "target/%s"
  :repositories [["clojars" "https://repo.clojars.org/"]
                 ["cider-snapshots" "https://cider-ci.org/maven/"]]
  :profiles {:dev {:dependencies [[ring/ring-devel "1.11.0"]
                                  [cider/cider-nrepl "0.28.5"]
                                  [nrepl/nrepl "0.8.3"]]
                   :resource-paths ["dev"]}}

  :plugins [[lein-cloverage "1.2.4"]
            [cider/cider-nrepl "0.28.5"]]
  :main ^:skip-aot splitbro.core
  :repl-options {:init-ns splitbro.core}
  :jvm-opts ["-Xmx2g"])
