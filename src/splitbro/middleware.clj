(ns splitbro.middleware
  (:require [buddy.auth.backends.session :refer [session-backend]]
            [buddy.auth.middleware :refer [wrap-authentication wrap-authorization]]
            [buddy.auth :refer [authenticated? throw-unauthorized]]
            [buddy.auth.accessrules :refer [restrict]]
            [buddy.auth.http :as http]
            [buddy.sign.jwt :as jwt]
            [buddy.hashers :as hashers]
            [muuntaja.middleware :as muuntaja]
            [malli.core :as m]
            [ring.util.response :as resp]
            [ring.middleware.params :as params]
            [ring.middleware.keyword-params :as keyword-params]
            [ring.middleware.json :as json]
            [splitbro.config :as config]
            [com.brunobonacci.mulog :as mu]
            [clojure.string :as str]))
;; Response helpers
(defn success-response [data & [meta]]
  (resp/response (merge {:success true :data data} (when meta {:meta meta}))))
(defn error-response [message & [status]]
  (-> (resp/response {:success false :error message})
      (resp/status (or status 400))))
(defn created-response [data]
  (-> (success-response data)
      (resp/status 201)))
(defn not-found-response [message]
  (error-response message 404))
(defn unauthorized-response [message]
  (error-response message 401))
(defn forbidden-response [message]
  (error-response message 403))
;; JSON middleware
(defn wrap-json [handler]
  (-> handler
      params/wrap-params
      keyword-params/wrap-keyword-params
      json/wrap-json-response
      (json/wrap-json-body {:keywords? true})))
;; Exception handling middleware
(defn wrap-exception [handler]
  (fn [request]
    (try
      (handler request)
      (catch clojure.lang.ExceptionInfo e
        (let [ex-data (ex-data e)]
          (if (or (= (:type ex-data) :unauthorized)
                  (= (:type ex-data) :authentication))
            (do
              (mu/log ::auth-error :type (:type ex-data)
                                   :message (.getMessage e)
                                   :request (:uri request))
              (unauthorized-response "Authentication required"))
            (do
              (mu/log ::exception-info
                     :exception (str e)
                     :ex-data ex-data
                     :request (:uri request)
                     :method (:request-method request)
                     :params (:params request)
                     :body-params (:body-params request)
                     :session (:session request)
                     :headers (:headers request))
              (if (config/dev?)
                ;; In dev, include error details but no stack traces in response
                (-> (resp/response {:error "Internal server error"
                                    :message (.getMessage e)
                                    :ex-data ex-data})
                    (resp/status 500))
                ;; In prod, keep it simple
                (-> (resp/response {:error "Internal server error"
                                    :message (.getMessage e)})
                    (resp/status 500)))))))
      (catch Exception e
        (if (and (.getMessage e) (str/includes? (.getMessage e) "Unauthorized"))
          (do
            (mu/log ::auth-error
                   :message (.getMessage e)
                   :request (:uri request))
            (unauthorized-response "Authentication required"))
          (do
            (mu/log ::unhandled-exception
                   :exception (str e)
                   :class (class e)
                   :message (.getMessage e)
                   :request (:uri request)
                   :method (:request-method request)
                   :params (:params request)
                   :stack-trace (when (config/dev?)
                                  (map str (.getStackTrace e))))
            (if (config/dev?)
              ;; In dev, include full error details but no stack traces in response
              (-> (resp/response {:error "Internal server error"
                                  :message (.getMessage e)
                                  :class (str (class e))})
                  (resp/status 500))
              ;; In prod, keep it simple
              (-> (resp/response {:error "Internal server error"})
                  (resp/status 500)))))))))
;; Session-based authentication middleware
(defn wrap-session-auth [handler]
  (fn [request]
    (let [session (:session request)
          user-id (get session :user-id)]
      (if user-id
        (handler (assoc request :identity {:user-id user-id}))
        (throw-unauthorized)))))
;; Authentication middleware
(defn wrap-auth [handler]
  (wrap-session-auth handler))
;; Authentication helper functions
(defn authenticated-user [request]
  (or (when-let [identity (get-in request [:identity])]
        (get identity :user-id))
      ;; Also check session directly for test compatibility
      (when-let [user-id (get-in request [:session :user-id])]
        user-id)))
(defn require-auth [handler]
  (fn [request]
    (if (authenticated-user request)
      (handler request)
      (throw-unauthorized))))
;; CORS middleware
(defn wrap-cors [handler]
  (fn [request]
    (let [allowed-origins (get-in (config/get-config :cors) [:allowed-origins])
          origin (get-in request [:headers "origin"])
          response (handler request)]
      (if (or (nil? origin)
              (some #(= % origin) allowed-origins)
              (and (config/dev?)
                   (or (= origin "http://localhost:4000")
                       (= origin "http://localhost:3000"))))
        (-> response
            (resp/header "Access-Control-Allow-Origin" (or origin "*"))
            (resp/header "Access-Control-Allow-Methods" "GET, POST, PUT, DELETE, OPTIONS")
            (resp/header "Access-Control-Allow-Headers" "Content-Type, Authorization")
            (resp/header "Access-Control-Allow-Credentials" "true"))
        response))))
;; Request logging middleware
(defn wrap-request-logging [handler]
  (fn [request]
    (let [start-time (System/currentTimeMillis)]
      (if (config/dev?)
        ;; Enhanced logging for development
        (mu/log ::request-started-dev
               :method (:request-method request)
               :uri (:uri request)
               :query-string (:query-string request)
               :remote-addr (:remote-addr request)
               :user-agent (get-in request [:headers "user-agent"])
               :content-type (get-in request [:headers "content-type"])
               :content-length (get-in request [:headers "content-length"])
               :params (:params request)
               :body-params (when (#{:post :put :patch} (:request-method request))
                              (:body-params request))
               :session (:session request)
               :headers (:headers request))
        ;; Basic logging for production
        (mu/log ::request-started
               :method (:request-method request)
                :uri (:uri request)
                :remote-addr (:remote-addr request)))
      (let [response (handler request)
            end-time (System/currentTimeMillis)
            duration (- end-time start-time)]
        (if (config/dev?)
          ;; Enhanced completion logging for development
          (mu/log ::request-completed-dev
                 :status (:status response)
                 :uri (:uri request)
                 :method (:request-method request)
                 :duration-ms duration
                 :response-headers (:headers response))
          ;; Basic completion logging for production
          (mu/log ::request-completed
                 :status (:status response)
                  :uri (:uri request)
                  :duration-ms duration))
        response))))
;; JWT token generation (deprecated - using session auth instead)
(defn generate-jwt [user-id]
  (let [secret (get-in (config/get-config :auth) [:jwt-secret])
        expiry-hours (get-in (config/get-config :auth) [:token-expiry-hours] 24)
        expiry (* expiry-hours 60 60)  ; Convert hours to seconds
        current-time-seconds (quot (System/currentTimeMillis) 1000)
        claims {:user-id user-id
                :exp (+ current-time-seconds expiry)}]
    (jwt/sign secret claims)))
;; JWT token validation (deprecated - using session auth instead)
(defn validate-jwt [token]
  (try
    (let [secret (get-in (config/get-config :auth) [:jwt-secret])]
      (jwt/unsign secret token))
    (catch Exception e
      (mu/log ::jwt-validation-error :error (str e))
      nil)))
;; Password hashing and verification
(defn hash-password [password]
  (hashers/derive password {:algorithm :bcrypt+sha512}))
(defn verify-password [password password-hash]
  (when (and password password-hash (not (str/blank? password-hash)))
    (try
      ;; Try with bcrypt+sha512 first (existing hashes)
      (let [result (hashers/verify password password-hash)]
        (if (map? result)
          (:valid result)
          result))
      (catch Exception e
        (mu/log ::password-verification-error :error (str e))
        false))))
;; Request validation with Malli
(defn validate-request [schema data]
  (if (m/validate schema data)
    {:valid? true :data data}
    {:valid? false :errors (m/explain schema data)}))
;; Input validation middleware
(defn wrap-validate-request [schema handler]
  (fn [request]
    (let [validation (validate-request schema (:body request))]
      (if (:valid? validation)
        (handler request)
        (error-response (str "Validation failed: " (:errors validation)))))))
;; Rate limiting middleware (basic implementation)
(defn wrap-rate-limit [handler]
  (let [requests (atom {})]
    (fn [request]
      (let [remote-addr (:remote-addr request)
            current-time (System/currentTimeMillis)
            window-ms (* 60 1000)  ; 1 minute window
            max-requests 100]
        (swap! requests
               (fn [reqs]
                 (let [clean-reqs (into {}
                                       (filter #(> (- current-time (val %)) window-ms)
                                              reqs))
                       current-req-count (get clean-reqs remote-addr 0)]
                   (if (>= current-req-count max-requests)
                     clean-reqs
                     (assoc clean-reqs remote-addr (inc current-req-count))))))
        (if (>= (get @requests remote-addr 0) max-requests)
          (error-response "Rate limit exceeded. Please try again later." 429)
          (handler request))))))
;; Content Security Policy middleware
(defn wrap-csp [handler]
  (fn [request]
    (let [response (handler request)]
      (resp/header response
                   "Content-Security-Policy"
                   "default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline';"))))
;; Security headers middleware
(defn wrap-security-headers [handler]
  (fn [request]
    (let [response (handler request)]
      (-> response
          (resp/header "X-Content-Type-Options" "nosniff")
          (resp/header "X-Frame-Options" "DENY")
          (resp/header "X-XSS-Protection" "1; mode=block")
          (resp/header "Strict-Transport-Security" "max-age=31536000; includeSubDomains")))))

;; Context-based authentication

;; Extract parameters from request (body, query, path params)
(defn extract-params [request]
  {:body-params (:body-params request {})
   :query-params (:query-params request {})
   :path-params (:path-params request {})})

;; Create context from authenticated request
(defn create-context [request]
  {:user-id (authenticated-user request)
   :request-method (:request-method request)
   :uri (:uri request)
   :session (:session request)
   :headers (:headers request)
   :remote-addr (:remote-addr request)})

;; Context wrapper for handlers - handles authentication and parameter extraction
(defn with-context [handler-fn]
  (fn [request]
    (if-let [user-id (authenticated-user request)]
      (let [ctx (create-context request)
            params (extract-params request)]
        (handler-fn ctx params))
      (unauthorized-response "Authentication required"))))
