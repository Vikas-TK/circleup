-- CircleUp local PostgreSQL initialization script (Task B-01)
-- Executed automatically on first container boot when the data volume is empty.
-- Local development credentials only; never use these passwords in production.

-- 1. auth-service
CREATE USER auth_user WITH PASSWORD 'auth_pass';
CREATE DATABASE auth_db OWNER auth_user;
GRANT ALL PRIVILEGES ON DATABASE auth_db TO auth_user;

-- 2. location-service
CREATE USER location_user WITH PASSWORD 'location_pass';
CREATE DATABASE location_db OWNER location_user;
GRANT ALL PRIVILEGES ON DATABASE location_db TO location_user;

-- 3. group-service
CREATE USER group_user WITH PASSWORD 'group_pass';
CREATE DATABASE group_db OWNER group_user;
GRANT ALL PRIVILEGES ON DATABASE group_db TO group_user;

-- 4. media-service
CREATE USER media_user WITH PASSWORD 'media_pass';
CREATE DATABASE media_db OWNER media_user;
GRANT ALL PRIVILEGES ON DATABASE media_db TO media_user;

-- 5. expense-service
CREATE USER expense_user WITH PASSWORD 'expense_pass';
CREATE DATABASE expense_db OWNER expense_user;
GRANT ALL PRIVILEGES ON DATABASE expense_db TO expense_user;

-- 6. call-service
CREATE USER call_user WITH PASSWORD 'call_pass';
CREATE DATABASE call_db OWNER call_user;
GRANT ALL PRIVILEGES ON DATABASE call_db TO call_user;

-- 7. events-service
CREATE USER events_user WITH PASSWORD 'events_pass';
CREATE DATABASE events_db OWNER events_user;
GRANT ALL PRIVILEGES ON DATABASE events_db TO events_user;
