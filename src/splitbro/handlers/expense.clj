(ns splitbro.handlers.expense
  (:require [splitbro.models.expense :as expense-model]
            [splitbro.models.group :as group-model]
            [splitbro.models.balance :as balance-model]
            [splitbro.middleware :as middleware]
            [ring.util.response :as resp]
            [clojure.string :as str]
            [malli.core :as m]
            [com.brunobonacci.mulog :as mu]))

;; Schemas for input validation
(def expense-create-schema
  [:map
   [:description :string]
   [:amount :double]
   [:paid_by :int]
   [:group_id :int]
   [:split_between [:vector :int]]
   [:expense_date {:optional true} :string]])

(def expense-update-schema
  [:map
   [:description {:optional true} :string]
   [:amount {:optional true} :double]
   [:expense_date {:optional true} :string]])

(defn list-expenses [ctx params]
  (try
    (let [user-id (:user-id ctx)
          group-id (some-> (get-in params [:query-params :group_id]) Integer/parseInt)
          limit (or (some-> (get-in params [:query-params :limit]) Integer/parseInt) 50)
          expenses (if group-id
                     (expense-model/get-expenses-by-group group-id)
                     (expense-model/get-expenses-by-user user-id))
          filtered-expenses (take limit expenses)]
      (mu/log ::expenses-listed :user-id user-id :group-id group-id :count (count filtered-expenses))
      (middleware/success-response filtered-expenses))
    (catch Exception e
      (mu/log ::list-expenses-error :error (str e) :user-id (:user-id ctx))
      (middleware/error-response "Failed to list expenses" 500))))

(defn get-expense [ctx params]
  (try
    (let [user-id (:user-id ctx)
          expense-id (Integer/parseInt (get-in params [:path-params :id]))
          expense (expense-model/get-expense-by-id expense-id)]
      (if expense
        ;; Check if user has access to this expense
        (if (or (= user-id (:paid_by expense))
                 (group-model/is-group-member? (:group_id expense) user-id))
          (do
            (mu/log ::expense-retrieved :user-id user-id :expense-id expense-id)
            (middleware/success-response expense))
          (middleware/forbidden-response "Access denied to this expense"))
        (middleware/not-found-response "Expense not found")))
    (catch Exception e
      (mu/log ::get-expense-error :error (str e))
      (middleware/error-response "Failed to get expense" 500))))

(defn create-expense [ctx params]
  (let [expense-data (:body-params params)
        validation (middleware/validate-request expense-create-schema expense-data)]
    (if (:valid? validation)
      (try
        ;; Validate that the paid_by user is the authenticated user
        (if (not= (:paid_by expense-data) (:user-id ctx))
          (middleware/forbidden-response "You can only create expenses for yourself")
          ;; Validate group access
          (if (not (group-model/is-group-member? (:group_id expense-data) (:user-id ctx)))
            (middleware/forbidden-response "You are not a member of this group")
            ;; Validate that all split_between users are in the group
            (let [group-members (group-model/get-group-members (:group_id expense-data))
                  member-ids (map :id group-members)
                  split-users (:split_between expense-data)]
              (if (every? #(contains? (set member-ids) %) split-users)
                (let [result (expense-model/create-expense! expense-data)
                      expense-id (:id result)]
                  (mu/log ::expense-created 
                         :user-id (:user-id ctx) 
                         :expense-id expense-id
                         :amount (:amount expense-data)
                         :group-id (:group_id expense-data))
                  (if-let [new-expense (expense-model/get-expense-by-id expense-id)]
                    (middleware/success-response new-expense)
                    (middleware/error-response "Failed to retrieve created expense" 500)))
                (middleware/error-response "Some users in split_between are not group members" 400)))))
        (catch Exception e
          (mu/log ::create-expense-error :error (str e) :user-id (:user-id ctx))
          (middleware/error-response "Failed to create expense" 500)))
      (middleware/error-response (str "Invalid input: " (:errors validation)) 400))))

(defn update-expense [ctx params]
  (let [expense-id (Integer/parseInt (get-in params [:path-params :id]))
        expense-data (:body-params params)
        validation (middleware/validate-request expense-update-schema expense-data)]
    (if (:valid? validation)
      (try
        (if-let [existing-expense (expense-model/get-expense-by-id expense-id)]
          ;; Check if user owns this expense
          (if (not= (:user-id ctx) (:paid_by existing-expense))
            (middleware/forbidden-response "You can only update your own expenses")
            (let [result (expense-model/update-expense! expense-id expense-data)]
              (mu/log ::expense-updated 
                     :user-id (:user-id ctx) 
                     :expense-id expense-id)
              (if-let [updated-expense (expense-model/get-expense-by-id expense-id)]
                (middleware/success-response updated-expense)
                (middleware/error-response "Failed to retrieve updated expense" 500))))
          (middleware/not-found-response "Expense not found"))
        (catch Exception e
          (mu/log ::update-expense-error :error (str e) :user-id (:user-id ctx))
          (middleware/error-response "Failed to update expense" 500)))
      (middleware/error-response (str "Invalid input: " (:errors validation)) 400))))

(defn delete-expense [ctx params]
  (try
    (let [user-id (:user-id ctx)
          expense-id (Integer/parseInt (get-in params [:path-params :id]))]
      (if-let [expense (expense-model/get-expense-by-id expense-id)]
        ;; Check if user owns this expense
        (if (= user-id (:paid_by expense))
          (let [result (expense-model/delete-expense! expense-id)]
            (mu/log ::expense-deleted :user-id user-id :expense-id expense-id)
            (middleware/success-response {:message "Expense deleted successfully"}))
          (middleware/forbidden-response "You can only delete your own expenses"))
        (middleware/not-found-response "Expense not found")))
    (catch Exception e
      (mu/log ::delete-expense-error :error (str e) :user-id (:user-id ctx))
      (middleware/error-response "Failed to delete expense" 500))))

(defn get-user-expenses [ctx params]
  "Get expenses for the authenticated user with optional filtering"
  (try
    (let [user-id (:user-id ctx)
          group-id (some-> (get-in params [:query-params :group_id]) Integer/parseInt)
          from-date (get-in params [:query-params :from_date])
          to-date (get-in params [:query-params :to_date])
          expenses (expense-model/get-expenses-by-user user-id group-id from-date to-date)]
      (mu/log ::user-expenses-retrieved
             :user-id user-id
             :group-id group-id
             :from-date from-date
             :to-date to-date
             :count (count expenses))
      (middleware/success-response expenses))
    (catch Exception e
      (mu/log ::get-user-expenses-error :error (str e) :user-id (:user-id ctx))
      (middleware/error-response "Failed to get user expenses" 500))))

(defn get-group-expense-summary [ctx params]
  "Get a summary of expenses for a specific group"
  (try
    (let [user-id (:user-id ctx)
          group-id (Integer/parseInt (get-in params [:path-params :group-id]))]
      (if (group-model/is-group-member? group-id user-id)
        (let [summary (expense-model/get-group-expense-summary group-id)]
          (mu/log ::group-expense-summary-retrieved :user-id user-id :group-id group-id)
          (middleware/success-response summary))
        (middleware/forbidden-response "You are not a member of this group")))
    (catch Exception e
      (mu/log ::get-group-expense-summary-error :error (str e) :user-id (:user-id ctx))
      (middleware/error-response "Failed to get group expense summary" 500))))

(defn settle-expense [ctx params]
  "Mark an expense as settled between participants"
  (try
    (let [user-id (:user-id ctx)
          expense-id (Integer/parseInt (get-in params [:path-params :id]))
          settlement-data (:body-params params)]
      (if-let [expense (expense-model/get-expense-by-id expense-id)]
        ;; Check if user is part of this expense
        (if (and (= user-id (:paid_by expense))
                 (group-model/is-group-member? (:group_id expense) user-id))
          (let [result (expense-model/settle-expense! expense-id settlement-data)]
            (mu/log ::expense-settled 
                   :user-id user-id 
                   :expense-id expense-id
                   :settlement-data settlement-data)
            (middleware/success-response {:message "Expense marked as settled"}))
          (middleware/forbidden-response "You can only settle your own expenses"))
        (middleware/not-found-response "Expense not found")))
    (catch Exception e
      (mu/log ::settle-expense-error :error (str e) :user-id (:user-id ctx))
      (middleware/error-response "Failed to settle expense" 500))))
