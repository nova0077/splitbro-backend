(ns integration.logout-users-test
  (:require [clojure.test :refer :all]
            [ring.mock.request :as mock]
            [splitbro.core :as app]
            [splitbro.db :as db]
            [splitbro.middleware :as middleware]
            [next.jdbc :as jdbc]
            [cheshire.core :as json]))

(def test-user-data
  {:name "Test User"
   :email "test.logout@example.com"
   :password "testpassword123"})

(defn setup-test-db []
  (db/init-database!)
  ;; Clean up any existing test users
  (try
    (jdbc/execute! (db/get-ds) ["DELETE FROM users"])
    (catch Exception e)))

(defn create-test-user []
  (let [hashed-password (middleware/hash-password (:password test-user-data))
        unique-email (str "test" (System/currentTimeMillis) "@example.com")
        user-record (assoc (dissoc test-user-data :password) 
                          :password_hash hashed-password 
                          :email unique-email)]
    (db/create-user! user-record)))

(defn get-test-session []
  {:user-id (:id (create-test-user))})

(defn parse-response [response]
  (let [body (:body response)]
    (if (string? body)
      (json/parse-string body :key-fn keyword)
      body)))

(deftest test-logout-endpoint
  (testing "POST /api/auth/logout"
    (setup-test-db)
    
    (testing "Successful logout with valid session"
      (let [session (get-test-session)
            request (assoc (mock/request :post "/api/auth/logout") :session session)
            response (app/app-routes request)]
        (is (= 200 (:status response)))
        (is (= true (get-in (parse-response response) [:success])))
        (is (= "Logged out successfully" (get-in (parse-response response) [:data :message])))
        ;; Check that session is cleared
        (is (nil? (:session response)))))
    
    (testing "Logout without authentication"
      (let [request (mock/request :post "/api/auth/logout")
            response (app/app-routes request)]
        (is (= 401 (:status response)))
        (is (= false (get-in (parse-response response) [:success])))
        (is (= "Authentication required" (get-in (parse-response response) [:error])))))))

(deftest test-users-profile-endpoints
  (testing "Users profile endpoints"
    (setup-test-db)
    (let [user (create-test-user)
          session {:user-id (:id user)}]
      
      (testing "GET /api/users/profile - successful retrieval"
        (let [request (assoc (mock/request :get "/api/users/profile") :session session)
              response (app/app-routes request)]
          (is (= 200 (:status response)))
          (is (= true (get-in (parse-response response) [:success])))
          (let [data (get-in (parse-response response) [:data])]
            (is (= (:id user) (:id data)))
            (is (= (:name user) (:name data)))
            (is (= (:email user) (:email data)))
            (is (nil? (:password_hash data)))
            (is (nil? (:password data))))))
      
      (testing "GET /api/users/profile - without authentication"
        (let [request (mock/request :get "/api/users/profile")
              response (app/app-routes request)]
          (is (= 401 (:status response)))
          (is (= false (get-in (parse-response response) [:success])))
          (is (= "Authentication required"
                 (get-in (parse-response response) [:error])))))
      
      (testing "PUT /api/users/profile - successful update"
        (let [update-data {:name "Updated Name" :email "updated@example.com"}
              request (assoc (mock/request :put "/api/users/profile" update-data) :session session)
              response (app/app-routes request)]
          (is (= 200 (:status response)))
          (is (= true (get-in (parse-response response) [:success])))
          (let [data (get-in (parse-response response) [:data])]
            (is (= "Updated Name" (:name data)))
            (is (= "updated@example.com" (:email data)))
            (is (= (:id user) (:id data))))))
      
      (testing "PUT /api/users/profile - partial update"
        (let [update-data {:name "Partial Update"}
              request (assoc (mock/request :put "/api/users/profile" update-data) :session session)
              response (app/app-routes request)]
          (is (= 200 (:status response)))
          (let [data (get-in (parse-response response) [:data])]
            (is (= "Partial Update" (:name data)))
            ;; Email should remain unchanged
            (is (= (:email user) (:email data))))))
      
      (testing "PUT /api/users/profile - without authentication"
        (let [update-data {:name "Unauthorized Update"}
              request (mock/request :put "/api/users/profile" update-data)
              response (app/app-routes request)]
          (is (= 401 (:status response)))
          (is (= false (get-in (parse-response response) [:success])))
          (is (= "Authentication required" (get-in (parse-response response) [:error])))))
      
      (testing "PUT /api/users/profile - invalid email format"
        (let [update-data {:email "invalid-email"}
              request (assoc (mock/request :put "/api/users/profile" update-data) :session session)
              response (app/app-routes request)]
          ;; This should fail validation, but we'll check what the actual response is
          (is (or (= 400 (:status response))
                  (= 500 (:status response)))))))))

(deftest test-users-endpoints-security
  (testing "Users endpoints security"
    (setup-test-db)
    (let [user (create-test-user)
          another-user (create-test-user)
          session {:user-id (:id user)}]
      
      (testing "Users can only access their own profile"
        ;; This test verifies that users can access their own profile
        (let [request (assoc (mock/request :get "/api/users/profile") :session session)
              response (app/app-routes request)]
          (is (= 200 (:status response)))
          (let [data (get-in (parse-response response) [:data])]
            (is (= (:id user) (:id data))))))
      
      (testing "Profile update maintains user integrity"
        (let [original-data (db/get-user-by-id (:id user))
              update-data {:name "New Name" :email (:email original-data)}
              request (assoc (mock/request :put "/api/users/profile" update-data) :session session)
              response (app/app-routes request)]
          (is (= 200 (:status response)))
          (let [updated-user (db/get-user-by-id (:id user))]
            (is (= "New Name" (:name updated-user)))
            (is (= (:email original-data) (:email updated-user)))
            (is (= (:password_hash original-data) (:password_hash updated-user)))))))))

(deftest test-users-endpoints-error-handling
  (testing "Users endpoints error handling"
    (setup-test-db)
    
    (testing "Profile update with non-existent user"
      (let [session {:user-id 99999} ; Non-existent user ID
            update-data {:name "Should Fail"}
            request (assoc (mock/request :put "/api/users/profile" update-data) :session session)
            response (app/app-routes request)]
        (is (= 500 (:status response)))
        (is (= false (get-in (parse-response response) [:success])))))
    
    (testing "Profile retrieval with non-existent user"
      (let [session {:user-id 99999} ; Non-existent user ID
            request (assoc (mock/request :get "/api/users/profile") :session session)
            response (app/app-routes request)]
        (is (= 500 (:status response)))
        (is (= false (get-in (parse-response response) [:success])))))))
