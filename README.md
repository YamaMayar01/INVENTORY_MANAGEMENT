# Inventory and Sales Management System (IMS)

An academic group project developed at Kandahar University to manage inventory, purchasing, sales, stock transfers, customer accounts, and financial records through a web-based interface connected to Oracle Database.

**Project status: Completed — Academic Group Project (2026)**

## Overview

IMS brings warehouse and shop operations into one system. Its main objectives are to maintain accurate stock records, track product costs and selling prices, simplify daily business operations, reduce manual errors, and provide useful reports for decision-making.

## Technologies Used

| Technology | Purpose |
| --- | --- |
| Java | Backend server and business logic |
| HTML5, CSS3 | Frontend structure and styling |
| JavaScript | User interaction and API requests |
| Oracle Database 21c XE | Relational database management |
| JDBC (ojdbc11.jar) | Java-to-Oracle connectivity |
| SQL and PL/SQL | Database queries, procedures, functions and triggers |
| Git and GitHub | Version control and team collaboration |
| Visual Studio Code | Development environment |

## User Roles

| Administrator | Employee | Customer |
| --- | --- | --- |
| Manage authorized accounts | Sign in and access authorized operations | Register and sign in |
| Manage products, categories and suppliers | View products and stock | Browse available products |
| Manage shops, warehouse and inventory | Process authorized sales and invoices | Submit order requests |
| Manage purchases, sales, transfers and returns | Manage authorized customer information | View personal orders and account information |
| Manage discounts, credit payments, expenses and payroll | View relevant notifications | View applicable discounts |
| View reports and activity logs | | |

Access to each operation is controlled by the backend. Root administrator password changes are restricted to the root administrator.

## Core Features

### Account Management
- Role-based authentication, session management and logout.
- Administrator, employee and customer account management.
- Customer self-registration and account updates.
- Password hashing using PBKDF2 with HMAC-SHA256.

### Products and Inventory
- Hierarchical categories and subcategories.
- Product, supplier, shop and warehouse management.
- Product units, batch records, purchase costs, selling prices and expiry dates.
- Stock tracking by product and location, with minimum stock alarms and maximum stock limits.
- FIFO (First-In, First-Out) batch allocation and batch-based sales costing.
- Stock transfers between the warehouse and shops, stock movements and damaged product records.

### Purchases and Sales
- Multi-item purchase and sales orders.
- Purchase receiving, sales processing and customer order requests.
- Sales invoices and printable receipts.
- Cash and credit transactions, payment records and outstanding balances.
- Date-based customer discounts.
- Sales returns and supplier returns.

### Finance and Reporting
- Expense management and employee payroll.
- Profit and loss calculations and daily operations reports.
- Shop performance, supplier reports and best-selling products.
- Stock, overdue credit and pending order notifications.
- Activity logging and database audit triggers.
- Report exports to Microsoft Word (`.docx`) and Excel (`.xlsx`).

## System Architecture

The application uses a layered, client-server architecture. The frontend communicates with the Java backend through HTTP API requests. The backend handles business rules, authorization and database transactions through JDBC.

```mermaid
flowchart TD
    U["Administrator / Employee / Customer"] --> F["Presentation Layer<br/>HTML, CSS and JavaScript"]
    F -->|"HTTP API / JSON"| S["Java HTTP Server"]
    S --> A["Authentication and Authorization"]
    S --> B["Business Logic Layer<br/>Java modules"]
    B --> V["Validation and Transaction Management"]
    V --> D["Data Access Layer<br/>JDBC"]
    D --> O[("Oracle Database<br/>SQL and PL/SQL")]
```

## Project Structure

The main application source files are organized as follows:

```text
INVENTORY_MANAGEMENT/
├── .vscode/
│   ├── settings.json
│   └── tasks.json
├── backend/
│   └── src/
│       ├── Connn.java
│       ├── Server.java
│       ├── Passwords.java
│       ├── Accounts.java
│       ├── Admins.java
│       ├── Employees.java
│       ├── Customers.java
│       ├── Products.java
│       ├── Batches.java
│       ├── Inventory.java
│       ├── Shops.java
│       ├── Suppliers.java
│       ├── Orders.java
│       ├── PurchaseOrders.java
│       ├── SalesOrders.java
│       ├── Transfers.java
│       ├── SaleReturns.java
│       ├── SupplierReturns.java
│       ├── DamagedProducts.java
│       ├── Discounts.java
│       ├── Notifications.java
│       ├── DailyOperations.java
│       ├── Profit.java
│       ├── Expenses.java
│       ├── Payroll.java
│       └── Audit.java
├── database/                 # Oracle schema and PL/SQL scripts
├── lib/
│   └── ojdbc11.jar           # Oracle JDBC driver
├── frontend/
│   ├── css/
│   │   ├── role.css
│   │   └── dashboard.css
│   ├── js/
│   │   ├── api.js
│   │   ├── role-login.js
│   │   ├── customer.js
│   │   ├── dashboard.js
│   │   └── reports.js
│   ├── index.html
│   ├── admin-login.html
│   ├── employee-login.html
│   ├── customer.html
│   └── dashboard.html
├── docs/
├── run.ps1                   # PowerShell launcher
├── .gitignore
└── README.md
```

Java source files use the `com.inventory` package. The launcher compiles them into `backend/classes/com/inventory/`. Generated classes are not source files.

## Database Design

The Oracle installation script defines the following schema objects (counts refer to explicit definitions in the complete script, excluding automatically generated indexes):

| Database Object | Count |
| --- | ---: |
| Tables | 19 |
| Views | 41 |
| Functions | 9 |
| Stored procedures | 33 |
| Triggers | 26 |
| Explicit indexes | 36 |

### Relational Tables

| Table | Description |
| --- | --- |
| `IMS_ACCOUNT` | Administrator, employee and customer accounts, discounts and salary settings |
| `IMS_SHOP` | Shop and warehouse information |
| `IMS_SUPPLIER` | Supplier contact and business information |
| `IMS_CATEGORY` | Hierarchical categories and subcategories |
| `IMS_PRODUCT` | Product information, units and base prices |
| `IMS_STOCK` | Stock quantities, costs and limits by location |
| `IMS_ORDERS` | Purchase and sales order headers, payment and receiving status |
| `IMS_ORDER_ITEMS` | Individual items in purchase and sales orders |
| `IMS_MOVEMENT` | Stock movements, adjustments and damage losses |
| `IMS_PAYMENT` | Order payment records |
| `IMS_LOG` | System activities and audit records |
| `IMS_TRANSFER` | Stock transfer headers and status |
| `IMS_TRANSFER_DETAIL` | Individual products and quantities in transfers |
| `IMS_PRODUCT_BATCH` | Inventory batches, costs, prices, expiry and supplier information |
| `IMS_SALES_BATCH` | Batch allocations and costs for sold products |
| `IMS_EXPENSE` | Business expenses |
| `IMS_SALE_RETURN` | Customer sales return records and restocking status |
| `IMS_SUPPLIER_RETURN` | Products returned to suppliers |
| `IMS_PAYROLL` | Salary expense records by account and month |

Purchase and sales orders share the `IMS_ORDERS` and `IMS_ORDER_ITEMS` tables. The schema also defines separate views for working with these order types.

### Examples of Database Views

| View | Purpose |
| --- | --- |
| `V_INVENTORY` | Inventory information |
| `V_LOW_STOCK` | Low stock alerts |
| `V_CUSTOMER_CREDITS` | Outstanding customer balances |
| `V_OVERDUE_CREDITS` | Overdue credit sales |
| `V_ACTIVE_DISCOUNTS` | Active discounts |
| `V_DAMAGED_PRODUCTS` | Damaged stock records |
| `V_PROFIT_LOSS` | Financial performance |
| `V_DAILY_OPERATIONS` | Daily business operations |
| `V_TOP_5_PRODUCTS` | Best-selling products |
| `VW_SALES_LINE_COST` | Batch-based sales line costs |

### PL/SQL and Database Integrity

- Functions for stock, discounts, final prices, order totals, customer debt and shop profit.
- Stored procedures for records management, purchases, sales, payments, stock movements and transfers.
- Primary and foreign keys, composite keys, identity columns, unique and check constraints.
- Self-referencing relationships for account and category hierarchies.
- Unique indexes for active warehouse and shop name rules.
- Stock integrity checks and request identifiers for duplicate-request protection.
- Audit triggers to record database changes made through the application context.
- Installation-time checks for invalid views, functions, procedures and triggers.

## Installation and Setup

### Requirements

- JDK 17 or newer compatible with the project, with `java` and `javac` available on PATH
- Oracle Database 21c XE (service: `XEPDB1`)
- Oracle JDBC driver at `lib/ojdbc11.jar`
- Git
- A web browser
- SQL*Plus or Oracle SQL Developer for database installation
- Visual Studio Code (optional)

### 1. Clone the Repository

```bash
git clone https://github.com/YamaMayar01/INVENTORY_MANAGEMENT.git
cd INVENTORY_MANAGEMENT
```

### 2. Set Up Oracle Database

Start Oracle Database and its listener. Create or use a dedicated application schema in the `XEPDB1` pluggable database with the privileges required to create the application's database objects.

The complete installation script contains the tables, indexes, views, functions, procedures, triggers and initial root administrator record.

Run that script **once in an empty application schema**, using SQL*Plus or SQL Developer's Run Script command (F5). Use the actual filename of the complete installation script in the `database/` directory.

If the application schema is already installed, do not run the complete installation script again against existing data. Back up the database before applying schema changes.

The script initializes a root administrator with username `admin` and a stored password hash. Obtain the authorized initial login credentials from the project maintainer; do not publish passwords or reuse shared credentials in a deployment.

### 3. Configure Database Connectivity

The connection is configured in `backend/src/Connn.java`.

| Setting | Project default |
| --- | --- |
| JDBC URL | `jdbc:oracle:thin:@//localhost:1521/xepdb1` |
| Database username | `IMS1` |
| JDBC driver | `lib/ojdbc11.jar` |
| Database password | `INVENTORY_DB_PASSWORD` environment variable |

Update the JDBC URL or database username if your local Oracle environment differs. The Oracle database password is not the same as the application administrator password.

The project uses the local `lib/ojdbc11.jar` file. If it is not included in your checkout, obtain the Oracle JDBC driver from Oracle and place it in the `lib/` directory. No machine-specific Oracle installation path is required.

### 4. Run the Application

The PowerShell launcher (`run.ps1`) uses the project-local JDBC driver, compiles Java source files into `backend/classes/`, prompts for the Oracle schema password when necessary, checks the database connection and starts the Java HTTP server.

#### Option A: Visual Studio Code

1. Open the repository folder in VS Code.
2. Press **Ctrl + Shift + B** to run the configured build task.
3. Enter the Oracle password for `IMS1` when prompted.
4. Open the local URL displayed by the server if the browser does not open automatically.

The task configuration in `.vscode/tasks.json` launches `run.ps1`. The Java settings in `.vscode/settings.json` define the source directory, compiled output directory and local JDBC library.

#### Option B: PowerShell

From the repository root:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\run.ps1
```

To compile and test the Oracle connection without starting the server:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\run.ps1 -CheckConnection
```

Expected successful output includes:

```text
Compilation successful.
Database Connected
```

To start without automatically opening a browser:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\run.ps1 -NoBrowser
```

If the JDK is not on PATH, pass its `bin` directory using `-JdkBin`.

Keep the server terminal open while using the system. Press Ctrl+C to stop it. If you set the database password environment variable yourself, remove it from the current shell when finished:

```powershell
Remove-Item Env:INVENTORY_DB_PASSWORD -ErrorAction SilentlyContinue
```

### 5. Use the System

Select Administrator, Employee or Customer on the welcome page. Sign in using an authorized account, or register a new customer account. Each role has a dashboard with its authorized operations.

## Validation and Verification

The application includes input validation, role-based access checks, database constraints, transaction handling and audit logging. The connection-check command provides a repeatable way to verify a local Oracle installation.

The following scenarios are suitable for verifying the completed application in a local test environment:

- Account registration, authentication, logout and permissions.
- Product and inventory operations, stock limits, FIFO sales and multi-item orders.
- Purchase receiving, stock transfers, sales returns and supplier returns.
- Credit payments, discounts, expenses, payroll and financial reports.
- Invalid data, unauthorized requests, duplicate submissions, transaction rollbacks and stock integrity.

## Development Status

The academic implementation and project documentation are complete.

| Component | Status |
| --- | --- |
| Project structure and development environment | Completed |
| Oracle schema and PL/SQL | Completed |
| JDBC database connectivity | Completed |
| Authentication and account management | Completed |
| Products, categories and suppliers | Completed |
| Warehouse, shop and inventory management | Completed |
| Purchase and sales management | Completed |
| Stock transfers and returns | Completed |
| Discounts, credit and payments | Completed |
| Expenses, payroll and reporting | Completed |
| Activity logging and notifications | Completed |
| Frontend and backend integration | Completed |
| Startup scripts and documentation | Completed |

The completion status refers to the academic project scope; local database configuration and operational verification are environment-specific.

## Version Control and Collaboration

The project uses Git and GitHub for collaborative software development.

- Team members work on assigned modules in separate development branches.
- Changes are recorded in meaningful commits.
- Pull requests are reviewed before integration into the `main` branch.
- Database credentials, local configuration secrets and generated class files should not be committed.

## Project Team

| Name | Role |
| --- | --- |
| Mohammad Yama Mayar | Team Leader / Developer |
| Ehsanullah Zahirmal | Developer |
| Shamsulhaq Wesal | Developer |
| Dost Mohammad | Developer |

## Academic Information

| Item | Details |
| --- | --- |
| University | Kandahar University |
| Faculty | Computer Science |
| Courses | Software Engineering and Oracle Database |
| Project type | Academic group project |
| Academic year | 2026 |

## Purpose

This project demonstrates practical knowledge of software engineering, Java programming, relational database design, SQL and PL/SQL, web development, database connectivity and collaborative development.

Developed for academic and educational purposes.
