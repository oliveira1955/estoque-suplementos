CREATE TABLE staff_profiles (
 username VARCHAR(80) PRIMARY KEY REFERENCES users(username) ON DELETE CASCADE,
 display_name VARCHAR(120) NOT NULL,
 email VARCHAR(160) NOT NULL,
 department VARCHAR(100) NOT NULL,
 avatar VARCHAR(80)
);
