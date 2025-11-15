(ns splitbro.models.group
  (:require [next.jdbc :as jdbc]
            [next.jdbc.sql :as sql]
            [next.jdbc.date-time :as jdbc-dt]
            [next.jdbc.result-set :as rs]
            [splitbro.db :as db]
            [com.brunobonacci.mulog :as mu]
            [clojure.string :as str])
  (:import [java.time Instant]))


;; Group CRUD operations
(defn create-group! [group-data]
  (mu/log ::creating-group :name (:name group-data))
  (let [result (db/insert! :groups (assoc group-data :created_at (Instant/now)))
        group-id (get result (keyword "last_insert_rowid()"))]
    (mu/log ::group-created
           :result result
           :group-id group-id)
    (if (and result
             (seq result))
      group-id
      ;; Fallback: query for created group
      (when-let [[group-name created-by] [(:name group-data) (:created_by group-data)]]
        (jdbc/execute-one! (db/get-ds) ["SELECT * FROM groups WHERE name = ? AND created_by = ? ORDER BY id DESC LIMIT 1"
                    group-name created-by] {:builder-fn rs/as-unqualified-lower-maps})))))


(defn create-group-with-members!
  "Creates a group and adds members in a single transaction.
   group-data: map with :name, :description (optional), :created_by
   additional-members: collection of user IDs to add as members (can be empty)"
  [group-data additional-members]
  (mu/log ::creating-group-with-members
         :name (:name group-data)
         :created-by (:created_by group-data)
         :additional-members-count (count additional-members))
  (db/with-transaction
    (fn [tx]
      ;; Create group first
      (let [group-result (sql/insert! tx :groups (assoc group-data
                                                                :created_at (Instant/now)))]
        (let [group-id (when group-result
                         (get group-result (keyword "last_insert_rowid()")))]
          (when group-id
            ;; Always add the creator as a member
            (sql/insert! tx :group_members {:group_id group-id :user_id (:created_by group-data)})
            ;; Add additional members if provided (and not the creator)
            (doseq [member-id additional-members]
              (when (not= member-id (:created_by group-data))
                (sql/insert! tx :group_members {:group_id group-id :user_id member-id}))))
          ;; Return the created group
          (jdbc/execute-one! tx ["SELECT * FROM groups WHERE id = ?" group-id] {:builder-fn rs/as-unqualified-lower-maps}))))))


(defn get-group-by-id [id]
  (jdbc/execute-one! (db/get-ds) ["SELECT * FROM groups WHERE id = ?" id] {:builder-fn rs/as-unqualified-lower-maps}))


(defn get-groups-by-user [user-id]
  (jdbc/execute! (db/get-ds) ["SELECT g.*, GROUP_CONCAT(u.name || ':' || u.email || ':' || u.id) as member_info
           FROM groups g
           JOIN group_members gm ON g.id = gm.group_id
           LEFT JOIN users u ON gm.user_id = u.id
           WHERE g.id IN (
             SELECT DISTINCT group_id FROM group_members WHERE user_id = ?
           )
           GROUP BY g.id
           ORDER BY g.created_at DESC" user-id] {:builder-fn rs/as-unqualified-lower-maps}))


(defn update-group! [id group-data]
  (mu/log ::updating-group :group-id id)
  (let [result (db/update! :groups group-data ["id = ?" id])]
    (mu/log ::group-updated :group-id id)
    (when (and (number? result) (pos? result))
      (get-group-by-id id))))


(defn delete-group! [id]
  (mu/log ::deleting-group :group-id id)
  (let [result (db/delete! :groups ["id = ?" id])]
    (mu/log ::group-deleted :group-id id :result result)
    result))


;; Group member operations
(defn add-group-member!
  [group-id user-id]
  (mu/log ::adding-group-member
         :group-id group-id
         :user-id user-id)
  (let [result (db/insert! :group_members {:group_id group-id :user_id user-id})]
    (mu/log ::group-member-added
           :group-id group-id
           :user-id user-id)
    result))


(defn remove-group-member! [group-id user-id]
  (mu/log ::removing-group-member :group-id group-id :user-id user-id)
  (let [result (db/delete! :group_members ["group_id = ? AND user_id = ?" group-id user-id])]
    (mu/log ::group-member-removed :group-id group-id :user-id user-id)
    result))


(defn get-group-members [group-id]
  "Get all members of a group with their details"
  (jdbc/execute! (db/get-ds) ["SELECT u.*, gm.joined_at
                FROM users u
                JOIN group_members gm ON u.id = gm.user_id
                WHERE gm.group_id = ?
                ORDER BY gm.joined_at ASC" group-id]
               {:builder-fn rs/as-unqualified-lower-maps}))


(defn is-group-member? [group-id user-id]
  "Check if a user is a member of a group"
  (let [result (jdbc/execute-one! (db/get-ds) ["SELECT COUNT(*) as count FROM group_members WHERE group_id = ? AND user_id = ?" group-id user-id])]
    (pos? (:count result))))


(defn add-group-members! [group-id user-ids]
  "Add multiple users to a group"
  (doseq [user-id user-ids]
    (add-group-member! group-id user-id)))


(defn remove-group-members! [group-id user-ids]
  "Remove multiple users from a group"
  (doseq [user-id user-ids]
    (remove-group-member! group-id user-id)))


;; Group search and filtering
(defn search-groups [search-term user-id]
  "Search groups by name that the user is a member of"
  (let [search-pattern (str "%" search-term "%")]
    (jdbc/execute! (db/get-ds) ["SELECT DISTINCT g.*
                FROM groups g
                JOIN group_members gm ON g.id = gm.group_id
                WHERE g.name LIKE ? AND gm.user_id = ?
                ORDER BY g.name ASC"
                search-pattern user-id]
               {:builder-fn rs/as-unqualified-lower-maps})))


(defn get-group-stats [group-id]
  "Get group statistics like member count, expense count, etc."
  (let [member-count (-> (jdbc/execute-one! (db/get-ds) ["SELECT COUNT(*) as count FROM group_members WHERE group_id = ?" group-id])
                        :count
                        (or 0))
        expense-count (-> (jdbc/execute-one! (db/get-ds) ["SELECT COUNT(*) as count FROM expenses WHERE group_id = ?" group-id])
                          :count
                          (or 0))
        total-expenses (-> (jdbc/execute-one! (db/get-ds) ["SELECT COALESCE(SUM(amount), 0) as total FROM expenses WHERE group_id = ?" group-id])
                            :total
                            (or 0))]
    {:group_id group-id
     :member_count member-count
     :expense_count expense-count
     :total_expenses total-expenses}))


;; Group balance operations
(defn get-group-balance-summary [group-id]
  "Get a summary of all balances in a group"
  (jdbc/execute! (db/get-ds) ["SELECT u.name as user_name, u.email as user_email, b.balance_amount
                FROM balances b
                LEFT JOIN users u ON b.user_id = u.id
                WHERE b.group_id = ?
                ORDER BY ABS(b.balance_amount) DESC" group-id]
               {:builder-fn rs/as-unqualified-lower-maps}))


;; Validation helpers
(defn valid-group-name? [name]
  "Basic group name validation"
  (and (string? name)
       (> (count name) 2)
       (< (count name) 100)))


(defn can-user-join-group? [group-id user-id]
  "Check if a user can join a group (not already a member)"
  (not (is-group-member? group-id user-id)))
