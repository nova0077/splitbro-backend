(ns splitbro.models.balance
  (:require [next.jdbc :as jdbc]
            [next.jdbc.sql :as sql]
            [next.jdbc.date-time :as jdbc-dt]
            [next.jdbc.result-set :as rs]
            [splitbro.db :as db]
            [com.brunobonacci.mulog :as mu]
            [clojure.string :as str])
  (:import [java.time Instant]))


;; Balance CRUD operations
(defn get-user-balance [user-id group-id]
  (jdbc/execute-one! (db/get-ds) ["SELECT balance_amount FROM balances
               WHERE user_id = ? AND (group_id = ? OR group_id IS NULL)
               ORDER BY group_id DESC LIMIT 1" user-id group-id]
              {:builder-fn rs/as-unqualified-lower-maps}))


(defn get-group-balances [group-id]
  (jdbc/execute! (db/get-ds) ["SELECT b.*, u.name as user_name
           FROM balances b
           LEFT JOIN users u ON b.user_id = u.id
           WHERE b.group_id = ?
           ORDER BY b.balance_amount DESC" group-id]
              {:builder-fn rs/as-unqualified-lower-maps}))


(defn get-user-balances [user-id]
  (jdbc/execute! (db/get-ds) ["SELECT b.balance_amount as amount, b.group_id, g.name as group_name,
           CASE
             WHEN b.balance_amount > 0 THEN (SELECT u.name FROM users u WHERE u.id != ? AND u.id IN (
               SELECT user_id FROM balances WHERE group_id = b.group_id AND balance_amount < 0 LIMIT 1
             ))
             ELSE (SELECT u.name FROM users u WHERE u.id != ? AND u.id IN (
               SELECT user_id FROM balances WHERE group_id = b.group_id AND balance_amount > 0 LIMIT 1
             ))
           END as with_user
           FROM balances b
           LEFT JOIN groups g ON b.group_id = g.id
           WHERE b.user_id = ?
           ORDER BY b.updated_at DESC" user-id user-id user-id]
              {:builder-fn rs/as-unqualified-lower-maps}))


(defn update-balance! [user-id group-id amount-change]
  (mu/log ::updating-balance :user-id user-id :group-id group-id :amount-change amount-change)
  (let [current-balance (or (:balance_amount (get-user-balance user-id group-id)) 0)
        new-balance (+ current-balance amount-change)
        result (db/with-transaction
                  (fn [tx]
                    (jdbc/execute! tx
                      ["INSERT OR REPLACE INTO balances (user_id, group_id, balance_amount, updated_at)
                        VALUES (?, ?, ?, CURRENT_TIMESTAMP)"
                       user-id group-id new-balance])))]
    (mu/log ::balance-updated :user-id user-id :group-id group-id :new-balance new-balance)
    result))


(defn settle-balance! [from-user-id to-user-id group-id amount]
  (mu/log ::settling-balance :from-user-id from-user-id :to-user-id to-user-id :group-id group-id :amount amount)
  (db/with-transaction
    (fn [tx]
      ;; Deduct from the payer
      (jdbc/execute! tx
        ["INSERT OR REPLACE INTO balances (user_id, group_id, balance_amount, updated_at)
          VALUES (?, ?,
                  COALESCE((SELECT balance_amount FROM balances
                            WHERE user_id = ? AND group_id = ?), 0) - ?,
                  CURRENT_TIMESTAMP)"
         from-user-id group-id from-user-id group-id amount])
      ;; Add to the receiver
      (jdbc/execute! tx
        ["INSERT OR REPLACE INTO balances (user_id, group_id, balance_amount, updated_at)
          VALUES (?, ?,
                  COALESCE((SELECT balance_amount FROM balances
                            WHERE user_id = ? AND group_id = ?), 0) + ?,
                  CURRENT_TIMESTAMP)"
         to-user-id group-id to-user-id group-id amount])))
  (mu/log ::balance-settled :from-user-id from-user-id :to-user-id to-user-id :group-id group-id :amount amount))


;; Balance calculation and settlement
(defn calculate-group-balance-summary [group-id]
  "Calculate a comprehensive balance summary for a group"
  (let [balances (get-group-balances group-id)
        total-positive (->> balances
                           (filter #(pos? (:balance_amount %)))
                           (map :balance_amount)
                           (reduce + 0))
        total-negative (->> balances
                           (filter #(neg? (:balance_amount %)))
                           (map :balance_amount)
                           (reduce + 0))]
    {:group_id group-id
     :balances balances
     :total_owed total-positive
     :total_owes (Math/abs total-negative)
     :is_balanced (= total-positive (Math/abs total-negative))}))


(defn get-settlement-suggestions [group-id]
  "Get settlement suggestions to minimize transactions in a group"
  (let [balances (get-group-balances group-id)
        creditors (->> balances
                      (filter #(pos? (:balance_amount %)))
                      (sort-by :balance_amount >))
        debtors (->> balances
                    (filter #(neg? (:balance_amount %)))
                    (sort-by :balance_amount <))]
    (loop [creditors creditors
           debtors debtors
           settlements []]
      (if (and (seq creditors) (seq debtors))
        (let [creditor (first creditors)
              debtor (first debtors)
              creditor-amount (:balance_amount creditor)
              debtor-amount (Math/abs (:balance_amount debtor))
              settlement-amount (min creditor-amount debtor-amount)]
          (recur
            (if (= settlement-amount creditor-amount)
              (rest creditors)
              (assoc (vec creditors) 0 (update creditor :balance_amount - settlement-amount)))
            (if (= settlement-amount debtor-amount)
              (rest debtors)
              (assoc (vec debtors) 0 (update debtor :balance_amount + settlement-amount)))
            (conj settlements {:from (:user_name debtor)
                             :from_id (:user_id debtor)
                             :to (:user_name creditor)
                             :to_id (:user_id creditor)
                             :amount settlement-amount})))
        settlements))))


(defn settle-all-in-group! [group-id]
  "Automatically settle all balances in a group using optimal settlement suggestions"
  (let [suggestions (get-settlement-suggestions group-id)]
    (db/with-transaction
      (fn [tx]
        (doseq [suggestion suggestions]
          (jdbc/execute! tx
            ["INSERT OR REPLACE INTO balances (user_id, group_id, balance_amount, updated_at)
              VALUES (?, ?,
                      COALESCE((SELECT balance_amount FROM balances
                                WHERE user_id = ? AND group_id = ?), 0) - ?,
                      CURRENT_TIMESTAMP)"
             (:from_id suggestion) group-id (:from_id suggestion) group-id (:amount suggestion)])
          (jdbc/execute! tx
            ["INSERT OR REPLACE INTO balances (user_id, group_id, balance_amount, updated_at)
              VALUES (?, ?,
                      COALESCE((SELECT balance_amount FROM balances
                                WHERE user_id = ? AND group_id = ?), 0) + ?,
                      CURRENT_TIMESTAMP)"
             (:to_id suggestion) group-id (:to_id suggestion) group-id (:amount suggestion)]))))
    suggestions))


;; Balance history and analytics
(defn get-balance-history [user-id group-id limit]
  "Get balance change history for a user in a group"
  (jdbc/execute! (db/get-ds) ["SELECT updated_at, balance_amount
               FROM balances
               WHERE user_id = ? AND group_id = ?
               ORDER BY updated_at DESC
               LIMIT ?"
               user-id group-id limit]
              {:builder-fn rs/as-unqualified-lower-maps}))


(defn get-user-balance-summary [user-id]
  "Get a summary of all balances for a user across all groups"
  (let [balances (get-user-balances user-id)
        total-owed (->> balances
                        (filter #(pos? (:amount %)))
                        (map :amount)
                        (reduce + 0))
        total-owes (->> balances
                       (filter #(neg? (:amount %)))
                       (map :amount)
                       (reduce + 0)
                        Math/abs)]
    {:user_id user-id
     :balances balances
     :total_owed total-owed
     :total_owes total-owes
     :net_balance (- total-owed total-owes)
     :group_count (count (distinct (map :group_id balances)))}))


;; Balance validation and helpers
(defn valid-balance-amount? [amount]
  "Basic balance amount validation"
  (and (number? amount)
       (>= amount -1000000)
       (<= amount 1000000)))


(defn get-user-balance-in-group [user-id group-id]
  "Get specific balance for a user in a group"
  (let [result (jdbc/execute-one! (db/get-ds) ["SELECT balance_amount
                FROM balances
                WHERE user_id = ? AND group_id = ?"
                user-id group-id]
               {:builder-fn rs/as-unqualified-lower-maps})]
    (:balance_amount result 0)))


(defn has-outstanding-balance? [user-id group-id]
  "Check if a user has an outstanding balance in a group"
  (let [balance (get-user-balance-in-group user-id group-id)]
    (not (zero? balance))))


(defn zero-all-balances-in-group! [group-id]
  "Reset all balances to zero in a group (for testing or admin purposes)"
  (mu/log ::zeroing-balances :group-id group-id)
  (let [balances (get-group-balances group-id)]
    (db/with-transaction
      (fn [tx]
        (doseq [balance balances]
          (jdbc/execute! tx
            ["INSERT OR REPLACE INTO balances (user_id, group_id, balance_amount, updated_at)
              VALUES (?, ?, 0, CURRENT_TIMESTAMP)"
             (:user_id balance) group-id]))))
    (count balances)))
