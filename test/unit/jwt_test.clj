(ns unit.jwt-test
  (:require [clojure.test :refer :all]
            [splitbro.middleware :as middleware]
            [splitbro.config :as config]))

(deftest test-jwt-generation-and-validation
  (testing "JWT generation and validation functionality"
    (let [test-user-id 123
          token (middleware/generate-jwt test-user-id)]
      
      (testing "JWT generation"
        (is (string? token))
        (is (> (count token) 0)))
      
      (testing "JWT validation" 
        (let [validated (middleware/validate-jwt token)] 
          (is (map? validated)) 
          (is (= (:user-id validated) test-user-id))
          (is (contains? validated :exp)))))
      
      (testing "JWT validation with invalid token"
        (let [invalid-token "invalid.jwt.token"]
          (is (nil? (middleware/validate-jwt invalid-token))))
      
      (testing "JWT generation with different user IDs"
        (let [token1 (middleware/generate-jwt 1)
              token2 (middleware/generate-jwt 2)]
          (is (not= token1 token2))
          (let [validated1 (middleware/validate-jwt token1)
                validated2 (middleware/validate-jwt token2)]
            (is (= (:user-id validated1) 1))
            (is (= (:user-id validated2) 2))))))))

(deftest test-jwt-expiration
  (testing "JWT token expiration"
    (let [test-user-id 123
          token (middleware/generate-jwt test-user-id)]
      
      (testing "Token contains expiration claim"
        (let [validated (middleware/validate-jwt token)]
          (is (contains? validated :exp))
          (is (integer? (:exp validated)))
          (is (> (:exp validated) (quot (System/currentTimeMillis) 1000)))))
      
      (testing "Token expiry time is reasonable (24 hours from config)"
        (let [validated (middleware/validate-jwt token)
              current-time (quot (System/currentTimeMillis) 1000)
              expiry-hours (get-in (config/get-config :auth) [:token-expiry-hours] 24)
              expected-expiry (+ current-time (* expiry-hours 60 60))]
          (is (<= (:exp validated) expected-expiry))
          (is (> (:exp validated) current-time)))))))

(deftest test-jwt-config-dependency
  (testing "JWT functionality depends on proper configuration"
    (let [jwt-secret (config/get-config :auth :jwt-secret)]
      
      (testing "JWT secret is configured"
        (is (string? jwt-secret))
        (is (not (clojure.string/blank? jwt-secret))))
      
      (testing "JWT generation works with configured secret"
        (let [token (middleware/generate-jwt 456)]
          (is (string? token))
          (is (> (count token) 0))
          (let [validated (middleware/validate-jwt token)]
            (is (map? validated))
            (is (= (:user-id validated) 456))))))))

(deftest test-jwt-error-handling
  (testing "JWT error handling"
    (testing "Empty token handling"
      (is (nil? (middleware/validate-jwt ""))))
    
    (testing "Nil token handling"
      (is (nil? (middleware/validate-jwt nil))))
    
    (testing "Malformed token handling"
      (is (nil? (middleware/validate-jwt "not.a.jwt.token"))))))