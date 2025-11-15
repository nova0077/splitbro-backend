(ns splitbro.models.expense
  (:require [next.jdbc :as jdbc]
            [next.jdbc.sql :as sql]
            [next.jdbc.date-time :as jdbc-dt]
            [next.jdbc.result-set :as rs]
            [splitbro.db :as db]
            [com.brunobonacci.mulog :as mu]
            [clojure.string :as str])
  (:import [java.time Instant]))


;; Expense CRUD operations
(defn create-expense! [expense-data]
  (mu/log ::creating-expense :description (:description expense-data))
  (let [result (db/insert! :expenses (assoc expense-data :created_at (Instant/now)))
        expense-id (get result (keyword "last_insert_rowid()"))]
    (mu/log ::expense-created :result result)
    expense-id))


(defn get-expense-by-id [id]
  (jdbc/execute-one! (db/get-ds) ["SELECT e.id, e.description, e.amount, e.category, e.paid_by, e.group_id, e.created_at, u.name as paid_by_name, g.name as group_name
               FROM expenses e
               LEFT JOIN users u ON e.paid_by = u.id
               LEFT JOIN groups g ON e.group_id = g.id
               WHERE e.id = ?" id] {:builder-fn rs/as-unqualified-lower-maps}))


(defn get-expenses-by-group [group-id]
  (jdbc/execute! (db/get-ds) ["SELECT e.id, e.description, e.amount, e.category, e.paid_by, e.group_id, e.created_at, u.name as paid_by_name, g.name as group_name
           FROM expenses e
           LEFT JOIN users u ON e.paid_by = u.id
           LEFT JOIN groups g ON e.group_id = g.id
           WHERE e.group_id = ?
           ORDER BY e.created_at DESC" group-id] {:builder-fn rs/as-unqualified-lower-maps}))


(defn get-expenses-by-user [user-id]
  (jdbc/execute! (db/get-ds) ["SELECT e.id, e.description, e.amount, e.category, e.paid_by, e.group_id, e.created_at, u.name as paid_by_name, g.name as group_name
           FROM expenses e
           LEFT JOIN users u ON e.paid_by = u.id
           LEFT JOIN groups g ON e.group_id = g.id
           WHERE e.paid_by = ? OR e.id IN (
             SELECT expense_id FROM expense_shares WHERE user_id = ?
           )
           ORDER BY e.created_at DESC" user-id user-id] {:builder-fn rs/as-unqualified-lower-maps}))


(defn update-expense! [id expense-data]
  (mu/log ::updating-expense :expense-id id)
  (let [result (db/update! :expenses expense-data ["id = ?" id])]
    (mu/log ::expense-updated :expense-id id)
    (when (and (number? result) (pos? result))
      (get-expense-by-id id))))


(defn delete-expense! [id]
  (mu/log ::deleting-expense :expense-id id)
  (let [result (db/delete! :expenses ["id = ?" id])]
    (mu/log ::expense-deleted :expense-id id :result result)
    result))


;; Expense share operations
(defn create-expense-shares! [expense-id shares]
  (mu/log ::creating-expense-shares :expense-id expense-id :share-count (count shares))
  (doseq [share shares]
    (db/insert! :expense_shares (assoc share :expense_id expense-id)))
  (mu/log ::expense-shares-created :expense-id expense-id))


(defn get-expense-shares [expense-id]
  (jdbc/execute! (db/get-ds)
                 ["SELECT es.*, u.name as user_name, u.email as user_email
                   FROM expense_shares es
                   LEFT JOIN users u ON es.user_id = u.id
                   WHERE es.expense_id = ?" expense-id]
                 {:builder-fn rs/as-unqualified-lower-maps}))


(defn update-expense-shares! [expense-id shares]
  "Update expense shares (delete old ones and create new ones)"
  (db/with-transaction
    (fn [tx]
      ;; Delete existing shares
      (sql/delete! tx :expense_shares ["expense_id = ?" expense-id])
      ;; Create new shares
      (doseq [share shares]
        (sql/insert! tx :expense_shares (assoc share :expense_id expense-id))))))


(defn delete-expense-shares! [expense-id]
  "Delete all shares for an expense"
  (db/delete! :expense_shares ["expense_id = ?" expense-id]))


;; Expense search and filtering
(defn search-expenses [search-term user-id group-id]
  "Search expenses by description for a user or group"
  (let [search-pattern (str "%" search-term "%")]
    (cond
      (and user-id (not group-id))
      (jdbc/execute! (db/get-ds) ["SELECT e.*, u.name as paid_by_name, g.name as group_name
                   FROM expenses e
                   LEFT JOIN users u ON e.paid_by = u.id
                   LEFT JOIN groups g ON e.group_id = g.id
                   WHERE (e.paid_by = ? OR e.id IN (
                     SELECT expense_id FROM expense_shares WHERE user_id = ?
                   ))
                   AND e.description LIKE ?
                   ORDER BY e.created_at DESC"
                   user-id user-id search-pattern]
                  {:builder-fn rs/as-unqualified-lower-maps})
      (and group-id (not user-id))
      (jdbc/execute! (db/get-ds) ["SELECT e.*, u.name as paid_by_name, g.name as group_name
                   FROM expenses e
                   LEFT JOIN users u ON e.paid_by = u.id
                   LEFT JOIN groups g ON e.group_id = g.id
                   WHERE e.group_id = ?
                   AND e.description LIKE ?
                   ORDER BY e.created_at DESC"
                   group-id search-pattern]
                  {:builder-fn rs/as-unqualified-lower-maps})
      :else
      [])))


(defn get-expenses-by-date-range [start-date end-date user-id group-id]
  "Get expenses within a date range"
  (let [base-sql "SELECT e.*, u.name as paid_by_name, g.name as group_name
                   FROM expenses e
                   LEFT JOIN users u ON e.paid_by = u.id
                   LEFT JOIN groups g ON e.group_id = g.id "
        where-clauses (cond
                      (and user-id group-id)
                      ["WHERE (e.paid_by = ? OR e.id IN (SELECT expense_id FROM expense_shares WHERE user_id = ?))
                        AND e.group_id = ?
                        AND e.created_at >= ? AND e.created_at <= ?"]
                      user-id
                      ["WHERE (e.paid_by = ? OR e.id IN (SELECT expense_id FROM expense_shares WHERE user_id = ?))
                        AND e.created_at >= ? AND e.created_at <= ?"]
                      group-id
                      ["WHERE e.group_id = ?
                        AND e.created_at >= ? AND e.created_at <= ?"]
                      :else
                      ["WHERE e.created_at >= ? AND e.created_at <= ?"])
        params (cond
                 (and user-id group-id)
                 [user-id user-id group-id start-date end-date]
                 user-id
                 [user-id user-id start-date end-date]
                 group-id
                 [group-id start-date end-date]
                 :else
                 [start-date end-date])]
    (jdbc/execute! (db/get-ds) [(str base-sql (first where-clauses) " ORDER BY e.created_at DESC")
                                  (into [] (rest params))]
                   {:builder-fn rs/as-unqualified-lower-maps})))


;; Expense statistics
(defn get-expense-stats [user-id group-id]
  "Get expense statistics for a user or group"
  (let [base-select "SELECT COUNT(*) as count, COALESCE(SUM(amount), 0) as total,
                      COALESCE(AVG(amount), 0) as average
               FROM expenses "
        where-clause (cond
                     (and user-id group-id)
                     "WHERE (paid_by = ? OR id IN (SELECT expense_id FROM expense_shares WHERE user_id = ?)) AND group_id = ?"
                     user-id
                     "WHERE paid_by = ? OR id IN (SELECT expense_id FROM expense_shares WHERE user_id = ?)"
                     group-id
                     "WHERE group_id = ?"
                     :else
                     "")
        params (cond
                  (and user-id group-id)
                  [user-id user-id group-id]
                  user-id
                  [user-id user-id]
                  group-id
                  [group-id]
                  :else
                  [])]
    (when (seq params)
      (let [result (jdbc/execute-one! (db/get-ds) [(str base-select where-clause) params])]
        {:expense_count (:count result 0)
         :total_amount (:total result 0)
         :average_amount (:average result 0)}))))


;; Expense categories
(defn get-expense-categories [user-id group-id]
  "Get all expense categories used by a user or group"
  (let [base-sql "SELECT DISTINCT category
               FROM expenses e"
        where-clause (cond
                     (and user-id group-id)
                     " WHERE (e.paid_by = ? OR e.id IN (SELECT expense_id FROM expense_shares WHERE user_id = ?)) AND e.group_id = ? AND category IS NOT NULL"
                     user-id
                     " WHERE (e.paid_by = ? OR e.id IN (SELECT expense_id FROM expense_shares WHERE user_id = ?)) AND category IS NOT NULL"
                     group-id
                     " WHERE e.group_id = ? AND category IS NOT NULL"
                     :else
                     " WHERE category IS NOT NULL")
        params (cond
                  (and user-id group-id)
                  [user-id user-id group-id]
                  user-id
                  [user-id user-id]
                  group-id
                  [group-id]
                  :else
                  [])]
    (when (seq params)
      (jdbc/execute! (db/get-ds) [(str base-sql where-clause " ORDER BY category ASC")
                                    (into [] params)]
                     {:builder-fn rs/as-unqualified-lower-maps}))))


;; Validation helpers
(defn valid-expense-amount? [amount]
  "Basic expense amount validation"
  (and (number? amount)
       (> amount 0)
       (< amount 1000000))) ; Reasonable upper limit


(defn valid-expense-description? [description]
  "Basic expense description validation"
  (and (string? description)
       (> (count description) 3)
       (< (count description) 500)))


(defn can-user-access-expense? [expense-id user-id]
  "Check if a user can access an expense (paid for it or is a share recipient)"
  (let [result (jdbc/execute-one! (db/get-ds) ["SELECT COUNT(*) as count
                FROM expenses e
                LEFT JOIN expense_shares es ON e.id = es.expense_id
                WHERE e.id = ? AND (e.paid_by = ? OR es.user_id = ?)"
                expense-id user-id user-id])]
    (pos? (:count result 0))))


(defn get-group-expense-summary [group-id]
  "Get a summary of expenses for a specific group"
  (jdbc/execute! (db/get-ds) ["SELECT 
                e.id,
                e.description,
                e.amount,
                e.paid_by,
                e.created_at,
                u.name as paid_by_name,
                g.name as group_name,
                COUNT(DISTINCT es.user_id) as split_count
                FROM expenses e
                LEFT JOIN users u ON e.paid_by = u.id
                LEFT JOIN groups g ON e.group_id = g.id
                LEFT JOIN expense_shares es ON e.id = es.expense_id
                WHERE e.group_id = ?
                GROUP BY e.id, e.description, e.amount, e.paid_by, e.created_at, u.name, g.name
                ORDER BY e.created_at DESC" group-id]
               {:builder-fn rs/as-unqualified-lower-maps}))


(defn get-expenses-by-user [user-id & [group-id from-date to-date]]
  "Get expenses for a user with optional filtering by group and date range"
  (let [base-sql "SELECT e.id, e.description, e.amount, e.category, e.paid_by, e.group_id, e.created_at, u.name as paid_by_name, g.name as group_name
                 FROM expenses e
                 LEFT JOIN users u ON e.paid_by = u.id
                 LEFT JOIN groups g ON e.group_id = g.id "
        where-conditions (cond-> ["(e.paid_by = ? OR e.id IN (SELECT expense_id FROM expense_shares WHERE user_id = ?))"]
                          group-id (conj "AND e.group_id = ?")
                          from-date (conj "AND e.created_at >= ?")
                          to-date (conj "AND e.created_at <= ?"))
        params (cond-> [user-id user-id]
                 group-id (conj group-id)
                 from-date (conj from-date)
                 to-date (conj to-date))]
    (jdbc/execute! (db/get-ds) 
                   [(str base-sql "WHERE " (clojure.string/join " " where-conditions) " ORDER BY e.created_at DESC")
                    (into [] params)]
                   {:builder-fn rs/as-unqualified-lower-maps})))


(defn settle-expense! [expense-id settlement-data]
  "Mark an expense as settled between participants"
  ;; This is a placeholder implementation - you might want to add a settlement table
  ;; or add a settled flag to the expenses table
  (let [result (db/update! :expenses {:settled true :settled_at (Instant/now)} ["id = ?" expense-id])]
    (pos? result)))
