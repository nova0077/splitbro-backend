(ns splitbro.config
  (:require [aero.core :as aero]
            [clojure.java.io :as io]))
(def config
  (aero/read-config (io/resource "config.edn") {:profile (keyword (or (System/getenv "ENV") "dev"))}))
(defn get-config
  ([key]
   (get config key))
  ([key default]
   (get config key default)))
(defn get-env []
  (get-config :env "dev"))
(defn dev? []
  (= (get-env) "dev"))
(defn prod? []
  (= (get-env) "prod"))
(defn test? []
  (= (get-env) "test"))
(comment
  (get-config :port)
  (get-env)
  (dev?)
  (prod?)
  (test?))
