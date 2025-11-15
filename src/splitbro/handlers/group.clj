(ns splitbro.handlers.group
  (:require [splitbro.models.group :as group-model]
            [splitbro.models.balance :as balance-model]
            [splitbro.models.user :as user-model]
            [splitbro.middleware :as middleware]
            [ring.util.response :as resp]
            [clojure.string :as str]
            [malli.core :as m]
            [com.brunobonacci.mulog :as mu]))

;; Schemas for input validation
(def group-create-schema
  [:map
   [:name :string]
   [:description {:optional true} :string]])

(def group-update-schema
  [:map
   [:name {:optional true} :string]
   [:description {:optional true} :string]])

(def member-add-schema
  [:map
   [:user_id :int]])

(defn list-groups [ctx params]
  (try
    (let [user-id (:user-id ctx)
          groups (group-model/get-groups-by-user user-id)]
      (mu/log ::groups-listed :user-id user-id :count (count groups))
      (middleware/success-response groups))
    (catch Exception e
      (mu/log ::list-groups-error :error (str e) :user-id (:user-id ctx))
      (middleware/error-response "Failed to list groups" 500))))

(defn get-group [ctx params]
  (try
    (let [user-id (:user-id ctx)
          group-id (Integer/parseInt (get-in params [:path-params :id]))
          group (group-model/get-group-by-id group-id)]
      (if group
        ;; Check if user is a member of this group
        (if (group-model/is-group-member? group-id user-id)
          (let [group-with-members (group-model/get-group-by-id group-id)]
            (mu/log ::group-retrieved :user-id user-id :group-id group-id)
            (middleware/success-response group-with-members))
          (middleware/forbidden-response "You are not a member of this group"))
        (middleware/not-found-response "Group not found")))
    (catch Exception e
      (mu/log ::get-group-error :error (str e))
      (middleware/error-response "Failed to get group" 500))))

(defn create-group [ctx params]
  (let [group-data (:body-params params)
        validation (middleware/validate-request group-create-schema group-data)]
    (if (:valid? validation)
      (try
        (let [result (group-model/create-group! group-data)
              group-id (:id result)
              ;; Add the creator as a member of the group
              _ (group-model/add-group-member! group-id (:user-id ctx))
              group-with-members (group-model/get-group-by-id group-id)]
          (mu/log ::group-created 
                 :user-id (:user-id ctx) 
                 :group-id group-id
                 :name (:name group-data))
          (middleware/success-response group-with-members))
        (catch Exception e
          (mu/log ::create-group-error :error (str e) :user-id (:user-id ctx))
          (middleware/error-response "Failed to create group" 500)))
      (middleware/error-response (str "Invalid input: " (:errors validation)) 400))))

(defn add-member [ctx params]
  (let [member-data (:body-params params)
        validation (middleware/validate-request member-add-schema member-data)]
    (if (:valid? validation)
      (try
        (let [group-id (Integer/parseInt (get-in params [:path-params :id]))
              user-id (:user-id ctx)
              target-user-id (:user_id member-data)]
          ;; Check if the current user is a member of the group
          (if (group-model/is-group-member? group-id user-id)
            ;; Check if the target user exists
            (if-let [target-user (user-model/get-user-by-id target-user-id)]
              ;; Check if the target user is already a member
              (if (group-model/is-group-member? group-id target-user-id)
                (middleware/error-response "User is already a member of this group" 400)
                ;; Add the member
                (let [result (group-model/add-group-member! group-id target-user-id)]
                  (mu/log ::member-added 
                         :group-id group-id 
                         :added-by user-id 
                         :user-id target-user-id)
                  (middleware/success-response {:message "Member added successfully"})))
              (middleware/not-found-response "User not found"))
            (middleware/forbidden-response "You are not a member of this group")))
        (catch Exception e
          (mu/log ::add-member-error :error (str e) :user-id (:user-id ctx))
          (middleware/error-response "Failed to add member" 500)))
      (middleware/error-response (str "Invalid input: " (:errors validation)) 400))))

(defn remove-member [ctx params]
  (try
    (let [user-id (:user-id ctx)
          group-id (Integer/parseInt (get-in params [:path-params :id]))
          member-id (Integer/parseInt (get-in params [:query-params :user_id]))]
      ;; Check if the current user is a member of the group
      (if (group-model/is-group-member? group-id user-id)
        ;; Check if the target user is a member
        (if (group-model/is-group-member? group-id member-id)
          ;; Users can remove themselves, or group members can remove others
          (if (or (= user-id member-id)
                  (let [group (group-model/get-group-by-id group-id)]
                    (= (:created_by group) user-id)))
            (let [result (group-model/remove-group-member! group-id member-id)]
              (mu/log ::member-removed 
                     :group-id group-id 
                     :removed-by user-id 
                     :user-id member-id)
              (middleware/success-response {:message "Member removed successfully"}))
            (middleware/forbidden-response "You can only remove yourself or if you are the group owner"))
          (middleware/not-found-response "User is not a member of this group"))
        (middleware/forbidden-response "You are not a member of this group")))
    (catch Exception e
      (mu/log ::remove-member-error :error (str e) :user-id (:user-id ctx))
      (middleware/error-response "Failed to remove member" 500))))

(defn update-group [ctx params]
  (let [group-id   (Integer/parseInt (get-in params [:path-params :id]))
        group-data (:body-params params)
        validation (middleware/validate-request group-update-schema group-data)]
    (cond
      ;; Invalid input
      (not (:valid? validation))
      (middleware/error-response
       (str "Invalid input: " (:errors validation)) 400)

      :else
      (try
        (if-let [group (group-model/get-group-by-id group-id)]
          (cond
            ;; Not a member
            (not (group-model/is-group-member? group-id (:user-id ctx)))
            (middleware/forbidden-response "You are not a member of this group")

            ;; Not owner
            (not= (:created_by group) (:user-id ctx))
            (middleware/forbidden-response "Only group owners can update group details")

            ;; All good → update
            :else
            (let [_ (group-model/update-group! group-id group-data)
                  updated-group (group-model/get-group-by-id group-id)]
              (mu/log ::group-updated
                      :group-id group-id
                      :updated-by (:user-id ctx))
              (if updated-group
                (middleware/success-response updated-group)
                (middleware/error-response
                 "Failed to retrieve updated group" 500))))
          (middleware/not-found-response "Group not found"))
        (catch Exception e
          (mu/log ::update-group-error :error (str e) :user-id (:user-id ctx))
          (middleware/error-response "Failed to update group" 500))))))

(defn delete-group [ctx params]
  (try
    (let [user-id (:user-id ctx)
          group-id (Integer/parseInt (get-in params [:path-params :id]))]
      (if-let [group (group-model/get-group-by-id group-id)]
        ;; Only group owners can delete groups
        (if (= (:created_by group) user-id)
          (let [result (group-model/delete-group! group-id)]
            (mu/log ::group-deleted :group-id group-id :deleted-by user-id)
            (middleware/success-response {:message "Group deleted successfully"}))
          (middleware/forbidden-response "Only group owners can delete groups"))
        (middleware/not-found-response "Group not found")))
    (catch Exception e
      (mu/log ::delete-group-error :error (str e) :user-id (:user-id ctx))
      (middleware/error-response "Failed to delete group" 500))))

(defn get-group-members [ctx params]
  (try
    (let [user-id (:user-id ctx)
          group-id (Integer/parseInt (get-in params [:path-params :id]))]
      (if (group-model/is-group-member? group-id user-id)
        (let [members (group-model/get-group-members group-id)]
          (mu/log ::group-members-retrieved :user-id user-id :group-id group-id :count (count members))
          (middleware/success-response members))
        (middleware/forbidden-response "You are not a member of this group")))
    (catch Exception e
      (mu/log ::get-group-members-error :error (str e) :user-id (:user-id ctx))
      (middleware/error-response "Failed to get group members" 500))))

(defn search-groups [ctx params]
  "Search groups by name or description"
  (let [user-id (:user-id ctx)
        search-term (get-in params [:query-params :q])]
    (if (and search-term (> (count search-term) 2))
      (try
        (let [all-groups (group-model/search-groups search-term)
              ;; Filter to only include groups the user is a member of
              user-groups (filter #(group-model/is-group-member? (:id %) user-id) all-groups)]
          (mu/log ::groups-searched :user-id user-id :search-term search-term :count (count user-groups))
          (middleware/success-response user-groups))
        (catch Exception e
          (mu/log ::search-groups-error :error (str e) :user-id user-id)
          (middleware/error-response "Failed to search groups" 500)))
      (middleware/error-response "Search term must be at least 3 characters" 400))))

(defn get-group-stats [ctx params]
  "Get statistics for a specific group"
  (try
    (let [user-id (:user-id ctx)
          group-id (Integer/parseInt (get-in params [:path-params :id]))]
      (if (group-model/is-group-member? group-id user-id)
        (let [stats (group-model/get-group-stats group-id)]
          (mu/log ::group-stats-retrieved :user-id user-id :group-id group-id)
          (middleware/success-response stats))
        (middleware/forbidden-response "You are not a member of this group")))
    (catch Exception e
      (mu/log ::get-group-stats-error :error (str e) :user-id (:user-id ctx))
      (middleware/error-response "Failed to get group stats" 500))))