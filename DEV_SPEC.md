# Splitbro - Development Specification

## Project Overview

**Splitbro** is a Clojure-based Splitwise-like Progressive Web App (PWA) designed for expense sharing among friends and groups. The application provides a simple, intuitive interface for tracking shared expenses, managing groups, and calculating balances.

### Vision
Create a fast, reliable, and user-friendly expense tracking application that works seamlessly across all devices as a PWA, eliminating the need for native app development expertise.

### Core Principles
- **Simplicity**: Easy to use interface with minimal learning curve
- **Reliability**: Accurate financial calculations and data integrity
- **Performance**: Fast loading and responsive interactions
- **Accessibility**: Works on any device with a web browser

---

## Technical Architecture

### Technology Stack

#### Backend
- **Language**: Clojure (JVM)
- **Web Framework**: Ring + Compojure
- **Database**: SQLite with next.jdbc
- **Authentication**: JWT tokens with Buddy
- **Data Validation**: Malli
- **Configuration**: Aero
- **Build Tool**: Clojure CLI/deps.edn

#### Frontend (PWA)
- **Language**: ClojureScript with shadow-cljs
- **Framework**: Reagent (React wrapper for ClojureScript)
- **State Management**: Re-frame (Elm-inspired architecture)
- **UI Library**: Tailwind CSS with Garden (CSS-in-Clojure)
- **PWA Tools**: Workbox integration
- **Build Tool**: shadow-cljs

#### Development & Deployment
- **Web Server**: http-kit or Jetty
- **Packaging**: GraalVM native image (optional)
- **Deployment**: Docker container

### Why This Stack?

#### Clojure Advantages
1. **Immutability by default** - Perfect for financial data integrity
2. **STM (Software Transactional Memory)** - Excellent for concurrent balance updates
3. **Data-centric approach** - Natural fit for financial applications
4. **REPL-driven development** - Rapid iteration and debugging
5. **Minimal runtime errors** - Strong typing with spec/schema

#### ClojureScript + Re-frame Benefits
1. **Single language across stack** - Clojure for backend, ClojureScript for frontend
2. **Time-travel debugging** - Re-frame's devtools are amazing
3. **Functional UI** - Predictable state management
4. **Code sharing** - Share validation logic between frontend and backend

### Architecture Diagram

```
User Browser (ClojureScript + Reagent)
    ↕ HTTP/WebSockets
Clojure Backend (Ring + Compojure)
    ↕ next.jdbc
SQLite Database
```

---

## Data Models

### Users
```clojure
{:id integer
 :name string
 :email string
 :password_hash string
 :avatar_url string
 :created_at timestamp}
```

### Groups
```clojure
{:id integer
 :name string
 :created_by integer
 :created_at timestamp}
```

### Group Members
```clojure
{:id integer
 :group_id integer
 :user_id integer
 :joined_at timestamp}
```

### Expenses
```clojure
{:id integer
 :description string
 :amount decimal
 :category string
 :paid_by integer
 :group_id integer
 :created_at timestamp}
```

### Expense Shares
```clojure
{:id integer
 :expense_id integer
 :user_id integer
 :amount decimal}
```

### Balances
```clojure
{:id integer
 :user_id integer
 :group_id integer
 :balance_amount decimal
 :updated_at timestamp}
```

### Database Schema (SQLite DDL)

```sql
CREATE TABLE IF NOT EXISTS users (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  name TEXT NOT NULL,
  email TEXT UNIQUE NOT NULL,
  password_hash TEXT NOT NULL,
  avatar_url TEXT,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS groups (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  name TEXT NOT NULL,
  created_by INTEGER NOT NULL,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY (created_by) REFERENCES users(id)
);

CREATE TABLE IF NOT EXISTS group_members (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  group_id INTEGER NOT NULL,
  user_id INTEGER NOT NULL,
  joined_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY (group_id) REFERENCES groups(id),
  FOREIGN KEY (user_id) REFERENCES users(id)
);

CREATE TABLE IF NOT EXISTS expenses (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  description TEXT NOT NULL,
  amount DECIMAL(10,2) NOT NULL,
  category TEXT,
  paid_by INTEGER NOT NULL,
  group_id INTEGER,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY (paid_by) REFERENCES users(id),
  FOREIGN KEY (group_id) REFERENCES groups(id)
);

CREATE TABLE IF NOT EXISTS expense_shares (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  expense_id INTEGER NOT NULL,
  user_id INTEGER NOT NULL,
  amount DECIMAL(10,2) NOT NULL,
  FOREIGN KEY (expense_id) REFERENCES expenses(id),
  FOREIGN KEY (user_id) REFERENCES users(id)
);

CREATE TABLE IF NOT EXISTS balances (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id INTEGER NOT NULL,
  group_id INTEGER,
  balance_amount DECIMAL(10,2) DEFAULT 0,
  updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY (user_id) REFERENCES users(id),
  FOREIGN KEY (group_id) REFERENCES groups(id)
);
```

---

## API Endpoints

### Authentication
```
POST   /api/auth/register    # User registration
POST   /api/auth/login       # User login
POST   /api/auth/logout      # User logout
```

### User Management
```
GET    /api/users/profile    # Get user profile
PUT    /api/users/profile    # Update user profile
```

### Group Management
```
POST   /api/groups           # Create group
GET    /api/groups           # List user's groups
GET    /api/groups/:id       # Get group details
POST   /api/groups/:id/members # Add member to group
DELETE /api/groups/:id/members/:user_id # Remove member
```

### Expense Management
```
POST   /api/expenses         # Add expense
GET    /api/expenses         # List expenses
GET    /api/expenses/:id     # Get expense details
PUT    /api/expenses/:id     # Update expense
DELETE /api/expenses/:id     # Delete expense
```

### Balance Management
```
GET    /api/balances         # Get user balances
POST   /api/balances/settle  # Settle balance
GET    /api/balances/:group_id # Get group balances
```

---

## User Stories & Implementation Tasks

### Phase 1: Project Setup & Infrastructure

#### Epic 1: Project Initialization
**User Story**: As a developer, I want to set up the basic project structure so I can start building the application.

**Tasks**:
- [ ] Initialize Clojure project with deps.edn
- [ ] Setup shadow-cljs for ClojureScript
- [ ] Create directory structure (src/, resources/, test/)
- [ ] Configure basic dependencies (Ring, Compojure, next.jdbc, Buddy)
- [ ] Setup frontend dependencies (Reagent, Re-frame, shadow-cljs)
- [ ] Create basic HTML template for PWA
- [ ] Setup Tailwind CSS configuration
- [ ] Initialize Git repository

#### Epic 2: Database Setup
**User Story**: As a system, I need a properly configured database to store all application data reliably.

**Tasks**:
- [ ] Create SQLite database file
- [ ] Define database schema with DDL
- [ ] Setup database connection functions
- [ ] Create migration system
- [ ] Add database configuration
- [ ] Implement basic CRUD operations
- [ ] Add data validation with Malli
- [ ] Setup database seeding for development

### Phase 2: Authentication System

#### Epic 3: User Authentication
**User Story**: As a user, I want to register and login securely so I can access my expense data.

**Tasks**:
- [ ] Implement password hashing (bcrypt)
- [ ] Create user registration API endpoint
- [ ] Create user login API endpoint
- [ ] Implement JWT token generation
- [ ] Add JWT middleware for protected routes
- [ ] Create user logout functionality
- [ ] Add password reset flow
- [ ] Implement token refresh mechanism

#### Epic 4: User Management
**User Story**: As a user, I want to manage my profile information so my account stays up to date.

**Tasks**:
- [ ] Create user profile API endpoints
- [ ] Implement profile update functionality
- [ ] Add avatar upload (if needed)
- [ ] Create user profile frontend components
- [ ] Add profile validation
- [ ] Implement user settings page

### Phase 3: Core Features

#### Epic 5: Group Management
**User Story**: As a user, I want to create and manage groups so I can track expenses with different sets of people.

**Tasks**:
- [ ] Create group management API endpoints
- [ ] Implement group creation functionality
- [ ] Add member invitation system
- [ ] Create group list and detail views
- [ ] Implement member removal
- [ ] Add group settings
- [ ] Create group frontend components
- [ ] Add group validation

#### Epic 6: Expense Management
**User Story**: As a user, I want to add and manage expenses so I can track who owes what.

**Tasks**:
- [ ] Create expense CRUD API endpoints
- [ ] Implement expense creation with split logic
- [ ] Add expense categories
- [ ] Create expense listing and filtering
- [ ] Implement expense editing and deletion
- [ ] Add expense validation
- [ ] Create expense frontend components
- [ ] Add expense search functionality

#### Epic 7: Balance System
**User Story**: As a user, I want to see my balances with others so I know who owes me and who I owe.

**Tasks**:
- [ ] Implement balance calculation logic
- [ ] Create balance API endpoints
- [ ] Add real-time balance updates
- [ ] Implement settlement functionality
- [ ] Create balance history tracking
- [ ] Add balance frontend components
- [ ] Implement balance notifications
- [ ] Add balance export functionality

### Phase 4: PWA Features

#### Epic 8: PWA Implementation
**User Story**: As a user, I want to use the app like a native mobile app so I can access it easily on my phone.

**Tasks**:
- [ ] Create Web App Manifest
- [ ] Implement Service Worker for offline support
- [ ] Add app icons and splash screens
- [ ] Implement push notifications
- [ ] Add offline expense entry
- [ ] Implement data synchronization
- [ ] Add home screen installation
- [ ] Optimize for mobile devices

#### Epic 9: Polish & Optimization
**User Story**: As a user, I want a smooth and responsive experience so I enjoy using the app.

**Tasks**:
- [ ] Add loading states and spinners
- [ ] Implement error handling and user feedback
- [ ] Add animations and transitions
- [ ] Optimize performance
- [ ] Add accessibility features
- [ ] Implement dark mode
- [ ] Add responsive design
- [ ] Create comprehensive test suite

### Phase 5: Deployment

#### Epic 10: Production Deployment
**User Story**: As a developer, I want to deploy the application so users can access it online.

**Tasks**:
- [ ] Setup production configuration
- [ ] Create Docker container
- [ ] Configure deployment environment
- [ ] Setup CI/CD pipeline
- [ ] Add monitoring and logging
- [ ] Implement backup strategy
- [ ] Setup SSL/HTTPS
- [ ] Add performance monitoring

---

## Implementation Priority

### MVP (Minimum Viable Product) - Weeks 1-3

**Goal**: Basic expense tracking functionality for individual users and small groups.

**Must-have Features**:
1. **Project Setup** (Epic 1)
2. **Database Setup** (Epic 2)  
3. **User Authentication** (Epic 3)
4. **Basic Group Management** (Epic 5 - create/list groups)
5. **Basic Expense Management** (Epic 6 - add/list expenses)
6. **Simple Balance System** (Epic 7 - view balances)

**Key Deliverables**:
- User registration and login
- Create and join groups
- Add expenses with equal splitting
- View current balances
- Basic responsive design

### Version 1.0 - Weeks 4-6

**Goal**: Fully-featured expense tracking with enhanced user experience.

**Features**:
1. **Advanced Features** (Remaining tasks from Epics 5, 6, 7)
   - Group member management
   - Expense editing and deletion
   - Balance settlement
   - Expense categories
2. **User Management** (Epic 4)
   - Profile management
   - User settings
3. **Basic PWA** (Epic 8 - manifest and service worker)
   - App manifest
   - Basic offline support
   - Installable on home screen
4. **Polish** (Epic 9 - basic improvements)
   - Error handling
   - Loading states
   - Basic animations

### Version 2.0 - Weeks 7-8

**Goal**: Production-ready PWA with advanced features and deployment.

**Features**:
1. **Advanced PWA** (Remaining Epic 8 tasks)
   - Push notifications
   - Advanced offline capabilities
   - Full mobile optimization
2. **Advanced Polish** (Remaining Epic 9 tasks)
   - Dark mode
   - Advanced animations
   - Full accessibility support
   - Performance optimization
3. **Production Deployment** (Epic 10)
   - Docker containerization
   - CI/CD pipeline
   - Monitoring and logging
   - Production optimizations

---

## Development Environment Setup

### Prerequisites
- **Java**: JDK 11+
- **Clojure**: 1.11+
- **Node.js**: 14+ (for shadow-cljs)
- **SQLite3**: Latest version
- **Git**: Latest version

### Development Tools
- **Build Tools**: Clojure CLI + shadow-cljs
- **REPL**: Rebel Readline or IntelliJ Cursive
- **Database Tool**: DB Browser for SQLite
- **Browser**: Chrome/Firefox with developer tools
- **Version Control**: Git

### Project Structure
```
splitbro/
├── deps.edn                    # Project dependencies
├── shadow-cljs.edn            # ClojureScript build config
├── .gitignore                # Git ignore rules
├── README.md                 # Project documentation
├── src/
│   ├── splitbro/
│   │   ├── core.clj           # Main backend server
│   │   ├── db.clj             # Database operations
│   │   ├── auth.clj           # Authentication logic
│   │   ├── handlers.clj       # HTTP handlers
│   │   ├── validation.clj     # Data validation
│   │   ├── middleware.clj     # HTTP middleware
│   │   └── config.clj         # Configuration
│   └── splitbro_web/
│       ├── core.cljs          # Main frontend app
│       ├── db.cljs            # Frontend DB helpers
│       ├── events.cljs        # Re-frame events
│       ├── subs.cljs          # Re-frame subscriptions
│       ├── views.cljs         # UI components
│       ├── styles.clj         # Tailwind CSS styles
│       └── util.cljs          # Utility functions
├── resources/
│   ├── public/                # Static assets
│   │   ├── index.html         # PWA entry point
│   │   ├── manifest.json      # PWA manifest
│   │   ├── sw.js             # Service worker
│   │   ├── css/              # CSS files
│   │   ├── js/               # JavaScript files
│   │   └── images/           # Images and icons
│   ├── db.sqlite3            # SQLite database file
│   ├── config.edn            # Configuration
│   └── migrations/            # Database migrations
├── test/
│   ├── unit/                 # Unit tests
│   └── integration/          # Integration tests
└── docker/                    # Docker files
```

---

## Key Algorithms & Logic

### Balance Calculation

The balance system uses a running balance approach rather than tracking individual expense settlements:

#### When an expense is added:
1. For each participant: `balance -= (expense_total / participants)`
2. For payer: `balance += expense_total`

#### Example:
- User A pays $100 for 4 people (including A)
- Each person owes $25
- Balances update:
  - User A: +$75 (paid $100, owes $25)
  - User B: -$25
  - User C: -$25  
  - User D: -$25

#### When settlement occurs:
- Update the `Balances` table directly
- No need to track individual expense settlements

### Authentication Flow

1. **Registration**: Hash password with bcrypt, store user, return JWT token
2. **Login**: Verify credentials, generate JWT token with expiration
3. **Authorization**: JWT middleware validates token on protected routes
4. **Token Refresh**: Use refresh token to obtain new access token

### PWA Architecture

1. **App Manifest**: Defines app metadata, icons, and display mode
2. **Service Worker**: Caches assets, enables offline functionality
3. **Background Sync**: Queues offline actions for when online
4. **Push Notifications**: Real-time updates for expense activities

---

## Success Metrics

### Technical Metrics
- **Performance**: < 2s initial load time, < 100ms interactions
- **Reliability**: 99.9% uptime, < 0.1% error rate
- **PWA Score**: > 90 on Lighthouse PWA audit
- **Test Coverage**: > 80% code coverage

### User Experience Metrics
- **Onboarding**: < 2 minutes to create account and add first expense
- **Task Completion**: < 30 seconds to add expense, < 5s to view balance
- **Retention**: > 70% weekly active users
- **Satisfaction**: > 4.5/5 user rating

### Business Metrics
- **User Growth**: 100+ users in first month
- **Engagement**: 5+ expenses per user per week
- **Group Activity**: 3+ active users per group
- **Mobile Usage**: > 60% of usage from mobile devices

---

## Risk Management

### Technical Risks
1. **Data Integrity**: Use STM for balance updates, implement proper validation
2. **Performance**: Optimize database queries, implement caching
3. **Offline Sync**: Implement robust conflict resolution
4. **Security**: Use JWT, bcrypt, HTTPS, input validation

### Business Risks
1. **User Adoption**: Focus on simple UX, onboard test users early
2. **Competition**: Differentiate with simplicity and PWA advantages
3. **Scalability**: Design for horizontal scaling from start
4. **Maintenance**: Keep dependencies minimal, write comprehensive tests

### Mitigation Strategies
- Start with MVP, iterate based on user feedback
- Implement monitoring and alerting
- Regular security audits
- Automated testing and deployment
- Comprehensive documentation

---

## Future Enhancements

### Phase 3 (Post-Launch)
- **Advanced Analytics**: Spending insights, trends, reports
- **Multi-currency Support**: Handle international expenses
- **Receipt Scanning**: OCR for automatic expense entry
- **Budget Tracking**: Set and monitor spending limits
- **Recurring Expenses**: Monthly bills and regular payments

### Phase 4 (Growth)
- **Webhooks**: Integrations with other services
- **Export/Import**: Data portability features
- **Advanced Permissions**: Group roles and permissions
- **Audit Trail**: Complete transaction history
- **API for Third Parties**: Allow external integrations

### Phase 5 (Enterprise)
- **Teams & Organizations**: Business expense tracking
- **Advanced Reporting**: Custom reports and analytics
- **Workflow Automation**: Approval workflows
- **Multi-tenant Architecture**: Support multiple organizations
- **SLA Support**: Enterprise-level support and guarantees

---

## Conclusion

This development specification provides a comprehensive roadmap for building Splitbro, a Clojure-based Splitwise-like PWA. The combination of Clojure's functional programming approach, SQLite's simplicity, and PWA capabilities creates an excellent foundation for a reliable, performant expense tracking application.

The phased approach ensures that we deliver value quickly with an MVP while planning for future growth and enhancements. By focusing on user experience, data integrity, and technical excellence, Splitbro will provide a compelling alternative to existing expense tracking solutions.

Key success factors include:
1. **Simplicity** in both technology and user experience
2. **Reliability** through robust error handling and data validation
3. **Performance** with optimized algorithms and caching
4. **Accessibility** via PWA capabilities and responsive design

With this specification as our guide, we're well-positioned to build a successful expense tracking application that meets user needs and technical requirements.
