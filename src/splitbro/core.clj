(ns splitbro.core
  (:require [splitbro.config :as config]
            [splitbro.db :as db]
            [splitbro.handlers.auth :as auth-handlers]
            [splitbro.handlers.user :as user-handlers]
            [splitbro.handlers.group :as group-handlers]
            [splitbro.handlers.expense :as expense-handlers]
            [splitbro.handlers.balance :as balance-handlers]
            [splitbro.middleware :as middleware]
            [org.httpkit.server :as server]
            [reitit.ring :as ring]
            [muuntaja.core :as m]
            [muuntaja.middleware :as muuntaja]
            [ring.middleware.session :as session]
            [ring.middleware.session.cookie :as cookie]
            [clojure.java.io :as io]
            [com.brunobonacci.mulog :as mu]
            [com.brunobonacci.mulog.publisher :as mp])
  (:gen-class))

(def app-routes
  (-> (ring/router
        ["/api"
         ["/auth"
          ["/register" {:post auth-handlers/register-user}]
          ["/login" {:post auth-handlers/login-user}]
          ["/logout" {:post (middleware/with-context auth-handlers/logout-user)}]]
         ["/users"
          ["/profile" {:get (middleware/with-context user-handlers/get-profile)
                       :put (middleware/with-context user-handlers/update-profile)}]
          ["" {:get (middleware/with-context user-handlers/list-users)}]]
         ["/groups"
          ["" {:get (middleware/with-context group-handlers/list-groups)
               :post (middleware/with-context group-handlers/create-group)}]
          ["/:id" {:get (middleware/with-context group-handlers/get-group)}]
          ["/:id/members" {:post (middleware/with-context group-handlers/add-member)
                           :delete {:parameters {:path {:id string?}}
                                    :handler (middleware/with-context group-handlers/remove-member)}}]]
         ["/expenses"
          ["" {:get (middleware/with-context expense-handlers/list-expenses)
               :post (middleware/with-context expense-handlers/create-expense)}]
          ["/:id" {:get (middleware/with-context expense-handlers/get-expense)
                     :put (middleware/with-context expense-handlers/update-expense)
                     :delete (middleware/with-context expense-handlers/delete-expense)}]]
         ["/balances"
          ["" {:get (middleware/with-context balance-handlers/get-balances)
               :post (middleware/with-context balance-handlers/settle-balance)}]
          ["/:group-id" {:get (middleware/with-context balance-handlers/get-group-balances)}]]]
        {:data {:middleware [middleware/wrap-exception
                         middleware/wrap-json]}})
      (ring/ring-handler)
      (session/wrap-session {:store (cookie/cookie-store {:key (.getBytes "splitbro-key-16b")})
                             :cookie-attrs {:http-only true
                                           :secure false
                                           :same-site :lax}})
      (middleware/wrap-cors)
      (middleware/wrap-request-logging)))

(defonce server-instance (atom nil))
(defonce repl-instance (atom nil))

(defn configure-logging! []
  (when (config/dev?)
    (mu/start-publisher!
      {:type :console :pretty? true})
    (mu/log ::logging-configured :level "debug" :publisher "console"))
  (when (config/prod?)
    (mu/start-publisher!
      {:type :file :filename "logs/app.log"})
    (mu/log ::logging-configured :level "info" :publisher "file")))

(defn start-repl []
  (when (config/dev?)
    (let [repl-port 6969]
      (println (str "🔌 Development REPL Connection Info:"))
      (println (str "💡 Start separate REPL with: lein repl :port " repl-port))
      (println (str "📋 Then connect Calva to: localhost:" repl-port))
      (println (str "🔧 Use: Cmd+Shift+P → 'Calva: Connect to a Running REPL Server' → localhost:" repl-port))
      (println (str "🔧 Then load namespaces: (require 'splitbro.core :reload)"))
      (println (str "🔍 API debugging enabled - all requests logged"))
      (mu/log ::repl-info :port repl-port :message "REPL connection instructions provided"))))

(defn stop-repl []
  (when (config/dev?)
    (mu/log ::stopping-repl)
    (when-let [repl @repl-instance]
      (.close repl)
      (reset! repl-instance nil))))

(defn start-server []
  (mu/log ::starting-server)
  (db/init-database!)
  (let [port (config/get-config :port)]
    (reset! server-instance (server/run-server app-routes {:port port}))
    (mu/log ::server-started :port port)
    (println (str "🚀 Server running on port " port))
    (when (config/dev?)
      (println (str "🔧 Development mode enabled"))
      (println (str "📝 Logs are being printed to console"))
      (println (str "🔍 API endpoints available at http://localhost:" port "/api")))))

(defn stop-server []
  (mu/log ::stopping-server)
  (when-let [server @server-instance]
    (server/server-stop! server)
    (reset! server-instance nil)))

(defn init-app! []
  "Initialize the application with logging and REPL"
  (configure-logging!)
  (when (config/dev?)
    (start-repl))
  (mu/log ::app-initialized :env (config/get-env)))

(defn -main [& args]
  "Main entry point - initializes environment only"
  (init-app!)
  (start-server))

(defn restart-server []
  (stop-server)
  (start-server))

(defn shutdown-app! []
  "Gracefully shutdown the application"
  (mu/log ::shutting-down)
  (stop-server)
  (when (config/dev?)
    (stop-repl)))

;; Development utilities
(defn dev-restart! []
  "Development helper to restart the server with logging"
  (when (config/dev?)
    (println "🔄 Restarting development server...")
    (restart-server)))

(defn log-request-info [request]
  "Development helper to log detailed request information"
  (when (config/dev?)
    (mu/log ::debug-request
           :method (:request-method request)
           :uri (:uri request)
           :params (:params request)
           :body (:body request)
           :headers (:headers request))))

;; Development comment section for REPL usage
(comment
  ;; Start the server
  (start-server)
  ;; Stop the server
  (stop-server)
  ;; Restart the server
  (restart-server)
  ;; Development restart with logging
  (dev-restart!)
  ;; Debug a request
  (log-request-info {:request-method :get :uri "/api/users"})
  ;; Check current config
  (config/get-config :port)
  (config/dev?)
  (config/prod?)
  ;; Manual REPL start
  (start-repl)
  (stop-repl))
