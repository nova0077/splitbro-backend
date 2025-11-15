(ns splitbro.db
  (:require [next.jdbc :as jdbc]
            [next.jdbc.sql :as sql]
            [splitbro.config :as config]
            [splitbro.schema :as schema]
            [com.brunobonacci.mulog :as mu])
  (:import [java.time Instant]))


(def ds
  (delay
    (let [db-config (config/get-config :database)
          dbtype (:dbtype db-config)
          dbname (:dbname db-config)
          jdbc-url (str "jdbc:" dbtype ":" dbname)]
      (mu/log ::connecting-to-database :jdbc-url jdbc-url)
      (jdbc/get-datasource jdbc-url))))


(defn get-ds []
  @ds)


(defn init-database! []
  (mu/log ::initializing-database)
  (let [datasource (get-ds)]
    (doseq [ddl-stmt schema/database-schema]
      (jdbc/execute! datasource [ddl-stmt]))
    (mu/log ::database-initialized)))


(defn execute! [sql-params]
  (jdbc/execute! (get-ds) sql-params))


(defn query [sql-params]
  (jdbc/execute! (get-ds) sql-params))


(defn query-one [sql-params]
  (jdbc/execute-one! (get-ds) sql-params))


(defn insert! [table record]
  (let [result (sql/insert! (get-ds) table record)]
    (mu/log ::insert-result :table table :result result)
    result))


(defn update! [table record where-params]
  (sql/update! (get-ds) table record where-params))


(defn delete! [table where-params]
  (sql/delete! (get-ds) table where-params))


(defn with-transaction [f]
  (jdbc/with-transaction [tx (get-ds)]
    (f tx)))
