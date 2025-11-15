(ns splitbro.schema)


;; Database schema definitions organized by entity
(def user-table
  "CREATE TABLE IF NOT EXISTS users (
     id INTEGER PRIMARY KEY AUTOINCREMENT,
     name TEXT NOT NULL,
     email TEXT UNIQUE NOT NULL,
     password_hash TEXT NOT NULL,
     avatar_url TEXT,
     created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
   )")

(def group-table
  "CREATE TABLE IF NOT EXISTS groups (
     id INTEGER PRIMARY KEY AUTOINCREMENT,
     name TEXT NOT NULL,
     description TEXT,
     created_by INTEGER NOT NULL,
     created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
     FOREIGN KEY (created_by) REFERENCES users(id)
   )")

(def group-members-table
  "CREATE TABLE IF NOT EXISTS group_members (
     id INTEGER PRIMARY KEY AUTOINCREMENT,
     group_id INTEGER NOT NULL,
     user_id INTEGER NOT NULL,
     joined_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
     FOREIGN KEY (group_id) REFERENCES groups(id),
     FOREIGN KEY (user_id) REFERENCES users(id)
   )")
(def expense-table
  "CREATE TABLE IF NOT EXISTS expenses (
     id INTEGER PRIMARY KEY AUTOINCREMENT,
     description TEXT NOT NULL,
     amount DECIMAL(10,2) NOT NULL,
     category TEXT,
     paid_by INTEGER NOT NULL,
     group_id INTEGER,
     created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
     FOREIGN KEY (paid_by) REFERENCES users(id),
     FOREIGN KEY (group_id) REFERENCES groups(id)
   )")
(def expense-shares-table
  "CREATE TABLE IF NOT EXISTS expense_shares (
     id INTEGER PRIMARY KEY AUTOINCREMENT,
     expense_id INTEGER NOT NULL,
     user_id INTEGER NOT NULL,
     amount DECIMAL(10,2) NOT NULL,
     FOREIGN KEY (expense_id) REFERENCES expenses(id),
     FOREIGN KEY (user_id) REFERENCES users(id)
   )")
(def balances-table
  "CREATE TABLE IF NOT EXISTS balances (
     id INTEGER PRIMARY KEY AUTOINCREMENT,
     user_id INTEGER NOT NULL,
     group_id INTEGER,
     balance_amount DECIMAL(10,2) DEFAULT 0,
     updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
     FOREIGN KEY (user_id) REFERENCES users(id),
     FOREIGN KEY (group_id) REFERENCES groups(id)
   )")
(def schema-migrations-table
  "CREATE TABLE IF NOT EXISTS schema_migrations (
     version INTEGER PRIMARY KEY,
     description TEXT,
     applied_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
   )")

;; All tables in order of creation (considering dependencies)
(def all-tables
  [user-table
   group-table
   group-members-table
   expense-table
   expense-shares-table
   balances-table
   schema-migrations-table])


;; Convenience function to get all table definitions
(defn get-table-definitions []
  all-tables)


;; Table names for reference
(def table-names
  {:users "users"
   :groups "groups"
   :group_members "group_members"
   :expenses "expenses"
   :expense_shares "expense_shares"
   :balances "balances"
   :schema_migrations "schema_migrations"})


;; Legacy database schema vector for backward compatibility
(def database-schema
  all-tables)
