(ns splitbro.handlers.auth
  (:require [splitbro.models.user :as user-model]
            [splitbro.handlers.user :as user-handlers]
            [splitbro.middleware :as middleware]
            [ring.util.response :as resp]
            [clojure.string :as str]
            [malli.core :as m]
            [com.brunobonacci.mulog :as mu]))


;; Schemas for input validation
(def user-registration-schema
  [:map
   [:name :string]
   [:email :string]
   [:password :string]])

(def user-login-schema
  [:map
   [:email :string]
   [:password :string]])


;; Authentication Handlers
(defn register-user [request]
  (let [user-data (:body request)
        validation (middleware/validate-request user-registration-schema user-data)]
    (if (:valid? validation)
      (try
        (if-let [existing-user (user-model/get-user-by-email (:email user-data))]
          (middleware/error-response "Email already registered" 409)
          (let [hashed-password (middleware/hash-password (:password user-data))
                user-record {:name (:name user-data)
                             :email (:email user-data)
                             :password_hash hashed-password
                             :avatar_url (:avatar_url user-data)}
                created-user (user-model/create-user! user-record)
                response (middleware/created-response
                            {:user (user-model/get-user-profile (:id created-user))
                             :message "Registration successful"})]
            (mu/log ::user-registered :user-id (:id created-user) :email (:email user-data))
            (assoc response :session {:user-id (:id created-user)})))
        (catch Exception e
          (mu/log ::registration-error :error (str e))
          (middleware/error-response "Registration failed" 500)))
      (middleware/error-response (str "Invalid input: " (:errors validation)) 400))))


(defn login-user [request]
  (let [login-data (:body request)
        validation (middleware/validate-request user-login-schema login-data)]
    (if (:valid? validation)
      (try
        (if-let [user (user-model/get-user-by-email (:email login-data))]
          (if (middleware/verify-password (:password login-data) (:password_hash user))
            (let [response (middleware/success-response
                             {:user (user-model/get-user-profile (:id user))
                              :message "Login successful"})]
              (mu/log ::user-login-success :user-id (:id user))
              (assoc response :session {:user-id (:id user)}))
            (do
              (mu/log ::login-failed-invalid-password :user-id (:id user))
              (middleware/unauthorized-response "Invalid email or password")))
          (do
            (mu/log ::login-failed-user-not-found :email (:email login-data))
            (middleware/unauthorized-response "Invalid email or password")))
        (catch Exception e
          (mu/log ::login-error :error (str e))
          (middleware/error-response "Login failed" 500)))
      (middleware/error-response (str "Invalid input: " (:errors validation)) 400))))


(defn logout-user [ctx params]
  (mu/log ::user-logout :user-id (:user-id ctx))
  (-> (middleware/success-response {:message "Logged out successfully"})
      (assoc :session nil)))


(defn refresh-auth [request]
  "Refresh authentication status and return current user profile"
  (if-let [user-id (middleware/authenticated-user request)]
    (try
      (if-let [user (user-model/get-user-by-id user-id)]
        (middleware/success-response
          {:user (user-model/get-user-profile user-id)
           :authenticated true})
        (middleware/not-found-response "User not found"))
      (catch Exception e
        (mu/log ::refresh-auth-error :error (str e) :user-id user-id)
        (middleware/error-response "Failed to refresh auth" 500)))
    (middleware/unauthorized-response "Authentication required")))


;; Authentication validation helpers
(defn validate-auth [request]
  "Validate current authentication status without returning user data"
  (if-let [user-id (middleware/authenticated-user request)]
    (middleware/success-response {:authenticated true :user-id user-id})
    (middleware/unauthorized-response "Authentication required")))


;; Password reset handlers (placeholder for future implementation)
(defn request-password-reset [request]
  "Request password reset (placeholder implementation)"
  (let [email (get-in request [:body :email])]
    (if (user-model/valid-user-email? email)
      (do
        (mu/log ::password-reset-requested :email email)
        ;; In a real implementation, send email with reset token
        (middleware/success-response {:message "Password reset instructions sent"}))
      (middleware/error-response "Invalid email address" 400))))


(defn reset-password [request]
  "Reset password with token (placeholder implementation)"
  (let [reset-data (:body request)]
    ;; In a real implementation, validate token and update password
    (middleware/success-response {:message "Password reset successfully"})))
