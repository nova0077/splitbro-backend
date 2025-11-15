(ns unit.auth-test
  (:require [clojure.test :refer :all]
            [splitbro.db :as db]
            [splitbro.middleware :as middleware]
            [splitbro.config :as config]
            [next.jdbc :as jdbc]))

(def test-user-data
  {:name "Test User"
   :email "test.auth@example.com"
   :password "testpassword123"})

(defn setup-test-db []
  (db/init-database!)
  ;; Clean up any existing test user
  (try
    (jdbc/execute! (db/get-ds) ["DELETE FROM users WHERE email = ?" (:email test-user-data)])
    (catch Exception e)))

(defn create-test-user []
  (let [hashed-password (middleware/hash-password (:password test-user-data))
        user-record (assoc (dissoc test-user-data :password) :password_hash hashed-password)]
    (db/create-user! user-record)))

(deftest test-password-hashing-and-verification
  (testing "Password hashing and verification functionality"
    (let [password "testpassword123"
          hashed (middleware/hash-password password)]
      (is (string? hashed))
      (is (> (count hashed) 0))
      (is (middleware/verify-password password hashed))
      (is (not (middleware/verify-password "wrongpassword" hashed))))))

(deftest test-user-database-operations
  (testing "User database operations"
    (setup-test-db)
    
    (testing "User creation"
      (let [user (create-test-user)]
        (is (integer? (:id user)))
        (is (= (:name user) (:name test-user-data)))
        (is (= (:email user) (:email test-user-data)))
        (is (string? (:password_hash user)))
        (is (nil? (:password user))) ; Should not return password
        
        (testing "User retrieval by email"
          (let [retrieved-user (db/get-user-by-email (:email test-user-data))]
            (is (not (nil? retrieved-user)))
            (is (= (:id retrieved-user) (:id user)))
            (is (= (:email retrieved-user) (:email user)))))
        
        (testing "User retrieval by id"
          (let [retrieved-user (db/get-user-by-id (:id user))]
            (is (not (nil? retrieved-user)))
            (is (= (:id retrieved-user) (:id user)))
            (is (= (:email retrieved-user) (:email user)))))
        
        (testing "User update"
          (let [update-data {:name "Updated Name"}
                _ (db/update-user! (:id user) update-data)
                updated-user (db/get-user-by-id (:id user))]
            (is (= (:name updated-user) "Updated Name"))
            (is (= (:email updated-user) (:email user))))) ; Email should remain same
        ))))

(deftest test-authentication-flow
  (testing "Complete authentication flow"
    (setup-test-db)
    (let [user (create-test-user)]
      
      (testing "Valid login credentials"
        (let [found-user (db/get-user-by-email (:email test-user-data))]
          (is (not (nil? found-user)))
          (is (middleware/verify-password (:password test-user-data) (:password_hash found-user)))))
      
      (testing "Invalid password"
        (let [found-user (db/get-user-by-email (:email test-user-data))]
          (is (not (middleware/verify-password "wrongpassword" (:password_hash found-user))))))
      
      (testing "Non-existent user"
        (let [non-existent-user (db/get-user-by-email "nonexistent@example.com")]
          (is (nil? non-existent-user)))))))

(deftest test-session-authentication
  (testing "Session-based authentication middleware"
    (let [user-id 123
          mock-request {:session {:user-id user-id}}
          mock-request-no-session {}]
      
      (testing "Authenticated user extraction"
        (is (= (middleware/authenticated-user mock-request) user-id))
        (is (nil? (middleware/authenticated-user mock-request-no-session)))))))
