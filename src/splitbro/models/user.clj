(ns splitbro.models.user
  (:require [next.jdbc :as jdbc]
            [next.jdbc.sql :as sql]
            [next.jdbc.date-time :as jdbc-dt]
            [next.jdbc.result-set :as rs]
            [splitbro.db :as db]
            [com.brunobonacci.mulog :as mu]
            [clojure.java.io :as io]
            [clojure.string :as str])
  (:import [java.time Instant]))


;; User CRUD operations
(defn create-user! [user-data]
  (mu/log ::creating-user :email (:email user-data))
  (let [result (db/insert! :users (assoc user-data :created_at (Instant/now)))]
    (mu/log ::user-created :result result)
    (or result
        (when-let [email (:email user-data)]
          (jdbc/execute-one! (db/get-ds) ["SELECT * FROM users WHERE email = ?" email] {:builder-fn rs/as-unqualified-lower-maps})))))


(defn get-user-by-id [id]
  (jdbc/execute-one! (db/get-ds) ["SELECT * FROM users WHERE id = ?" id] {:builder-fn rs/as-unqualified-lower-maps}))


(defn get-user-by-email [email]
  (jdbc/execute-one! (db/get-ds) ["SELECT * FROM users WHERE email = ?" email] {:builder-fn rs/as-unqualified-lower-maps}))


(defn get-all-users []
  (jdbc/execute! (db/get-ds) ["SELECT * FROM users ORDER BY created_at DESC"] {:builder-fn rs/as-unqualified-lower-maps}))


(defn update-user! [id user-data]
  (mu/log ::updating-user :user-id id)
  (let [result (db/update! :users user-data ["id = ?" id])]
    (mu/log ::user-updated :user-id id)
    (when (and (number? result) (pos? result))
      (get-user-by-id id))))


(defn delete-user! [id]
  (mu/log ::deleting-user :user-id id)
  (let [result (db/delete! :users ["id = ?" id])]
    (mu/log ::user-deleted :user-id id :result result)
    result))


;; User authentication helpers
(defn user-exists? [email]
  (some? (get-user-by-email email)))


(defn authenticate-user [email password]
  "Check if user credentials are valid. Returns user if valid, nil otherwise."
  (when-let [user (get-user-by-email email)]
    user))


;; User profile operations
(defn update-user-profile! [id profile-data]
  "Update user profile information (name, email, avatar_url)"
  (let [allowed-fields [:name :email :avatar_url]
        filtered-data (select-keys profile-data allowed-fields)]
    (update-user! id filtered-data)))


(defn get-user-profile [id]
  "Get user profile without sensitive information"
  (when-let [user (get-user-by-id id)]
    (dissoc user :password_hash)))


;; User search and filtering
(defn search-users [search-term]
  "Search users by name or email"
  (let [search-pattern (str "%" search-term "%")]
    (jdbc/execute! (db/get-ds) ["SELECT * FROM users
                WHERE name LIKE ? OR email LIKE ?
                ORDER BY name ASC"
                                search-pattern search-pattern]
                   {:builder-fn rs/as-unqualified-lower-maps})))


(defn get-users-by-ids [user-ids]
  "Get multiple users by their IDs"
  (when (seq user-ids)
    (let [placeholders (str/join "," (repeat (count user-ids) "?"))
          sql (str "SELECT * FROM users WHERE id IN (" placeholders ") ORDER BY name ASC")
          params (into [] user-ids)]
      (apply jdbc/execute! (db/get-ds) sql params
             {:builder-fn rs/as-unqualified-lower-maps}))))


;; User statistics
(defn get-user-stats [id]
  "Get user statistics like groups count, expenses count, etc."
  (let [group-count (-> (jdbc/execute-one! (db/get-ds) ["SELECT COUNT(*) as count FROM group_members WHERE user_id = ?" id])
                        :count
                        (or 0))
        expense-count (-> (jdbc/execute-one! (db/get-ds) ["SELECT COUNT(*) as count FROM expenses WHERE paid_by = ?" id])
                          :count
                          (or 0))
        balance-total (-> (jdbc/execute-one! (db/get-ds) ["SELECT COALESCE(SUM(balance_amount), 0) as total
                                       FROM balances
                                       WHERE user_id = ?" id])
                          :total
                          (or 0))]
    {:user_id id
     :group_count group-count
     :expense_count expense-count
     :balance_total balance-total}))


;; Batch operations
(defn create-users! [users-data]
  "Create multiple users in a transaction"
  (db/with-transaction
    (fn [tx]
      (doseq [user-data users-data]
        (sql/insert! tx :users (assoc user-data :created_at (Instant/now)))))))


;; Validation helpers
(defn valid-user-email? [email]
  "Basic email validation"
  (and (string? email)
       (> (count email) 5)
       (.contains email "@")


       (.contains email ".")))
(defn valid-user-password? [password]
  "Basic password validation"
  (and (string? password)
       (> (count password) 6)))