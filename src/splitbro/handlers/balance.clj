(ns splitbro.handlers.balance
  (:require [splitbro.models.balance :as balance-model]
            [splitbro.middleware :as middleware]
            [ring.util.response :as resp]
            [clojure.string :as str]
            [malli.core :as m]
            [com.brunobonacci.mulog :as mu]))

;; Schemas for input validation
(def balance-settlement-schema
  [:map
   [:from_user_id :int]
   [:to_user_id :int]
   [:group_id {:optional true} :int]
   [:amount :number]])

;; Balance Handlers
(defn get-balances [ctx params]
  (try
    (let [user-id (:user-id ctx)
          balances (balance-model/get-user-balances user-id)]
      (mu/log ::balances-retrieved :user-id user-id :count (count balances))
      (middleware/success-response balances))
    (catch Exception e
      (mu/log ::get-balances-error :error (str e) :user-id (:user-id ctx))
      (middleware/error-response "Failed to get balances" 500))))

(defn get-group-balances [ctx params]
  (try
    (let [user-id (:user-id ctx)
          group-id (get-in params [:path-params :group-id])
          group-id-int (Integer/parseInt group-id)]
      (if (balance-model/has-outstanding-balance? user-id group-id-int)
        (let [balances (balance-model/get-group-balances group-id-int)]
          (mu/log ::group-balances-retrieved :group-id group-id :count (count balances))
          (middleware/success-response balances))
        (middleware/forbidden-response "You are not a member of this group")))
    (catch Exception e
      (mu/log ::get-group-balances-error :error (str e))
      (middleware/error-response "Failed to get group balances" 500))))

(defn settle-balance [ctx params]
  (let [settlement-data (:body-params params)
        validation (middleware/validate-request balance-settlement-schema settlement-data)]
    (if (:valid? validation)
      (try
        ;; Validate that the authenticated user is the one initiating the settlement
        (if (not= (:from_user_id settlement-data) (:user-id ctx))
          (middleware/forbidden-response "You can only settle your own balances")
          (do
            (balance-model/settle-balance!
              (:from_user_id settlement-data)
              (:to_user_id settlement-data)
              (:group_id settlement-data)
              (:amount settlement-data))
            (mu/log ::balance-settled 
                   :from_user_id (:from_user_id settlement-data) 
                   :to_user_id (:to_user_id settlement-data) 
                   :group_id (:group_id settlement-data) 
                   :amount (:amount settlement-data))
            (middleware/success-response {:message "Balance settled successfully"})))
        (catch Exception e
          (mu/log ::settle-balance-error :error (str e))
          (middleware/error-response "Failed to settle balance" 500)))
      (middleware/error-response (str "Invalid input: " (:errors validation)) 400))))

(defn get-balance-summary [ctx params]
  "Get a summary of all balances for a user across all groups"
  (try
    (let [user-id (:user-id ctx)
          summary (balance-model/get-user-balance-summary user-id)]
      (mu/log ::balance-summary-retrieved :user-id user-id)
      (middleware/success-response summary))
    (catch Exception e
      (mu/log ::get-balance-summary-error :error (str e) :user-id (:user-id ctx))
      (middleware/error-response "Failed to get balance summary" 500))))

(defn get-settlement-suggestions [ctx params]
  "Get settlement suggestions to minimize transactions in a group"
  (try
    (let [user-id (:user-id ctx)
          group-id (get-in params [:path-params :group-id])
          group-id-int (Integer/parseInt group-id)]
      (if (balance-model/has-outstanding-balance? user-id group-id-int)
        (let [suggestions (balance-model/get-settlement-suggestions group-id-int)]
          (mu/log ::settlement-suggestions-retrieved :group-id group-id :count (count suggestions))
          (middleware/success-response suggestions))
        (middleware/forbidden-response "You are not a member of this group")))
    (catch Exception e
      (mu/log ::get-settlement-suggestions-error :error (str e))
      (middleware/error-response "Failed to get settlement suggestions" 500))))

(defn settle-all-in-group [ctx params]
  "Automatically settle all balances in a group using optimal settlement suggestions"
  (try
    (let [user-id (:user-id ctx)
          group-id (get-in params [:path-params :group-id])
          group-id-int (Integer/parseInt group-id)]
      (if (balance-model/has-outstanding-balance? user-id group-id-int)
        (let [suggestions (balance-model/settle-all-in-group! group-id-int)]
          (mu/log ::group-balances-settled :group-id group-id :by-user-id user-id :settlements suggestions)
          (middleware/success-response 
            {:message "All balances settled successfully"
             :settlements suggestions}))
        (middleware/forbidden-response "You are not a member of this group")))
    (catch Exception e
      (mu/log ::settle-all-in-group-error :error (str e))
      (middleware/error-response "Failed to settle all balances" 500))))

(defn get-balance-history [ctx params]
  "Get balance change history for a user in a group"
  (try
    (let [user-id (:user-id ctx)
          group-id (get-in params [:path-params :group-id])
          group-id-int (Integer/parseInt group-id)
          limit (or (some-> (get-in params [:query-params :limit]) Integer/parseInt) 10)]
      (if (balance-model/has-outstanding-balance? user-id group-id-int)
        (let [history (balance-model/get-balance-history user-id group-id-int limit)]
          (mu/log ::balance-history-retrieved :user-id user-id :group-id group-id :limit limit :count (count history))
          (middleware/success-response history))
        (middleware/forbidden-response "You are not a member of this group")))
    (catch Exception e
      (mu/log ::get-balance-history-error :error (str e))
      (middleware/error-response "Failed to get balance history" 500))))

(defn validate-settlement-amount [ctx params]
  "Validate if a settlement amount is valid for the given users and group"
  (let [user-id (:user-id ctx)
        from-user-id (get-in params [:query-params :from_user_id])
        to-user-id (get-in params [:query-params :to_user_id])
        group-id (get-in params [:query-params :group_id])
        amount (get-in params [:query-params :amount])]
    (if (and from-user-id to-user-id amount group-id)
      (try
        (let [from-id-int (Integer/parseInt from-user-id)
              to-id-int (Integer/parseInt to-user-id)
              group-id-int (Integer/parseInt group-id)
              amount-float (Float/parseFloat amount)]
          (if (and (= from-user-id (str user-id))
                   (balance-model/valid-balance-amount? amount-float)
                   (balance-model/has-outstanding-balance? from-id-int group-id-int)
                   (balance-model/has-outstanding-balance? to-id-int group-id-int))
            (let [from-balance (balance-model/get-user-balance-in-group from-id-int group-id-int)
                  to-balance (balance-model/get-user-balance-in-group to-id-int group-id-int)]
              (if (and (pos? from-balance) (neg? to-balance) (>= (Math/abs from-balance) amount-float))
                (middleware/success-response 
                  {:valid true
                   :from_user_balance from-balance
                   :to_user_balance to-balance
                   :can_settle true})
                (middleware/success-response 
                  {:valid false
                   :reason "Invalid amount or balance conditions"
                   :from_user_balance from-balance
                   :to_user_balance to-balance})))
            (middleware/forbidden-response "You can only validate settlements for your own accounts")))
        (catch Exception e
          (mu/log ::validate-settlement-amount-error :error (str e))
          (middleware/error-response "Failed to validate settlement amount" 500)))
      (middleware/error-response "Missing required parameters: from_user_id, to_user_id, group_id, amount" 400))))
