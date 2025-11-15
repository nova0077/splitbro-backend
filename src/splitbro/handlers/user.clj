(ns splitbro.handlers.user
  (:require [splitbro.models.user :as user-model]
            [splitbro.middleware :as middleware]
            [ring.util.response :as resp]
            [clojure.string :as str]
            [malli.core :as m]
            [com.brunobonacci.mulog :as mu]))

;; User Profile Handlers
(defn get-profile [ctx params]
  (try
    (let [user-id (:user-id ctx)]
      (if-let [user (user-model/get-user-by-id user-id)]
        (middleware/success-response (user-model/get-user-profile user-id))
        (middleware/not-found-response "User not found")))
    (catch Exception e
      (mu/log ::get-profile-error :error (str e) :user-id (:user-id ctx))
      (middleware/error-response "Failed to get profile" 500))))

(defn update-profile [ctx params]
  (let [profile-data (:body-params params)
        validation (middleware/validate-request
                    [:map
                     [:name {:optional true} :string]
                     [:email {:optional true} :string]
                     [:avatar_url {:optional true} :string]]
                    profile-data)]
    (if (:valid? validation)
      (try
        (user-model/update-user-profile! (:user-id ctx) profile-data)
        (if-let [updated-user (user-model/get-user-by-id (:user-id ctx))]
          (do
            (mu/log ::profile-updated :user-id (:user-id ctx))
            (middleware/success-response (user-model/get-user-profile (:user-id ctx))))
          (middleware/not-found-response "User not found"))
        (catch Exception e
          (mu/log ::update-profile-error :error (str e) :user-id (:user-id ctx))
          (middleware/error-response "Failed to update profile" 500)))
      (middleware/error-response (str "Invalid input: " (:errors validation)) 400))))

(defn get-profile-stats [ctx params]
  "Get user statistics and profile information"
  (try
    (let [user-id (:user-id ctx)]
      (if-let [user (user-model/get-user-by-id user-id)]
        (let [stats (user-model/get-user-stats user-id)]
          (middleware/success-response
            {:user (user-model/get-user-profile user-id)
             :stats stats}))
        (middleware/not-found-response "User not found")))
    (catch Exception e
      (mu/log ::get-profile-stats-error :error (str e) :user-id (:user-id ctx))
      (middleware/error-response "Failed to get profile stats" 500))))

;; Users List Handlers
(defn list-users [ctx params]
  (try
    (let [user-id (:user-id ctx)
          search-term (get-in params [:query-params :search])
          users (if search-term
                   (user-model/search-users search-term)
                   (user-model/get-all-users))
          ;; Remove password hashes from all users
          safe-users (map #(user-model/get-user-profile (:id %)) users)]
      (mu/log ::users-listed :user-id user-id :count (count safe-users))
      (middleware/success-response safe-users))
    (catch Exception e
      (mu/log ::list-users-error :error (str e) :user-id (:user-id ctx))
      (middleware/error-response "Failed to list users" 500))))

(defn get-user [ctx params]
  "Get a specific user's public profile"
  (try
    (let [target-user-id (get-in params [:path-params :id])
          user (user-model/get-user-by-id (Integer/parseInt target-user-id))]
      (if user
        (middleware/success-response (user-model/get-user-profile (Integer/parseInt target-user-id)))
        (middleware/not-found-response "User not found")))
    (catch Exception e
      (mu/log ::get-user-error :error (str e))
      (middleware/error-response "Failed to get user" 500))))

(defn search-users [ctx params]
  "Search users by name or email"
  (let [user-id (:user-id ctx)
        search-term (get-in params [:query-params :q])]
    (if (and search-term (> (count search-term) 2))
      (try
        (let [users (user-model/search-users search-term)
              safe-users (map #(user-model/get-user-profile (:id %)) users)]
          (mu/log ::users-searched :user-id user-id :search-term search-term :count (count safe-users))
          (middleware/success-response safe-users))
        (catch Exception e
          (mu/log ::search-users-error :error (str e) :user-id user-id)
          (middleware/error-response "Failed to search users" 500)))
      (middleware/error-response "Search term must be at least 3 characters" 400))))

;; User Settings and Preferences
(defn update-password [ctx params]
  "Update user password"
  (let [user-id (:user-id ctx)
        password-data (:body-params params)
        validation (middleware/validate-request
                    [:map
                     [:current_password :string]
                     [:new_password :string]
                     [:confirm_password :string]]
                    password-data)]
    (if (:valid? validation)
      (try
        (if-let [user (user-model/get-user-by-id user-id)]
          (if (middleware/verify-password (:current_password password-data) (:password_hash user))
            (if (= (:new_password password-data) (:confirm_password password-data))
              (if (user-model/valid-user-password? (:new_password password-data))
                (let [hashed-password (middleware/hash-password (:new_password password-data))
                      result (user-model/update-user! user-id {:password_hash hashed-password})]
                  (mu/log ::password-updated :user-id user-id)
                  (middleware/success-response {:message "Password updated successfully"}))
                (middleware/error-response "New password must be at least 7 characters" 400))
              (middleware/error-response "New passwords do not match" 400))
            (middleware/unauthorized-response "Current password is incorrect"))
          (middleware/not-found-response "User not found"))
        (catch Exception e
          (mu/log ::update-password-error :error (str e) :user-id user-id)
          (middleware/error-response "Failed to update password" 500)))
      (middleware/error-response (str "Invalid input: " (:errors validation)) 400))))

(defn delete-account [ctx params]
  "Delete user account (requires password confirmation)"
  (let [user-id (:user-id ctx)
        delete-data (:body-params params)
        validation (middleware/validate-request
                    [:map
                     [:password :string]
                     [:confirm :string]]
                    delete-data)]
    (if (:valid? validation)
      (try
        (if-let [user (user-model/get-user-by-id user-id)]
          (if (= (:password delete-data) (:confirm delete-data))
            (if (middleware/verify-password (:password delete-data) (:password_hash user))
              (let [result (user-model/delete-user! user-id)]
                (mu/log ::account-deleted :user-id user-id)
                (middleware/success-response {:message "Account deleted successfully"}))
              (middleware/unauthorized-response "Password is incorrect"))
            (middleware/error-response "Password confirmation does not match" 400))
          (middleware/not-found-response "User not found"))
        (catch Exception e
          (mu/log ::delete-account-error :error (str e) :user-id user-id)
          (middleware/error-response "Failed to delete account" 500)))
      (middleware/error-response (str "Invalid input: " (:errors validation)) 400))))

;; User utilities
(defn get-users-by-ids [ctx params]
  "Get multiple users by their IDs (for batch operations)"
  (let [user-id (:user-id ctx)
        user-ids (get-in params [:body :user_ids])]
    (if (and user-ids (vector? user-ids) (seq user-ids))
      (try
        (let [users (user-model/get-users-by-ids user-ids)
              safe-users (map #(user-model/get-user-profile (:id %)) users)]
          (mu/log ::users-retrieved-by-ids :user-id user-id :requested-ids user-ids :count (count safe-users))
          (middleware/success-response safe-users))
        (catch Exception e
          (mu/log ::get-users-by-ids-error :error (str e) :user-id user-id)
          (middleware/error-response "Failed to get users" 500)))
      (middleware/error-response "Invalid user IDs provided" 400))))
