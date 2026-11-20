CREATE TABLE users (username VARCHAR(80) PRIMARY KEY, password VARCHAR(100) NOT NULL, enabled BOOLEAN NOT NULL);
CREATE TABLE authorities (username VARCHAR(80) NOT NULL REFERENCES users(username), authority VARCHAR(30) NOT NULL, UNIQUE(username, authority));
CREATE TABLE products (
 id UUID PRIMARY KEY, sku VARCHAR(60) NOT NULL UNIQUE, name VARCHAR(150) NOT NULL,
 brand VARCHAR(100) NOT NULL, variant VARCHAR(120) NOT NULL,
 price NUMERIC(14,2) NOT NULL CHECK(price > 0), min_stock INTEGER NOT NULL CHECK(min_stock >= 0)
);
CREATE TABLE lots (
 id UUID PRIMARY KEY, product_id UUID NOT NULL REFERENCES products(id), code VARCHAR(80) NOT NULL,
 expires_on DATE NOT NULL, unit_cost NUMERIC(14,2) NOT NULL CHECK(unit_cost >= 0),
 quantity INTEGER NOT NULL CHECK(quantity >= 0), UNIQUE(product_id, code)
);
CREATE INDEX lots_product_expiry ON lots(product_id, expires_on);
CREATE TABLE customers (
 id UUID PRIMARY KEY, name VARCHAR(150) NOT NULL, cpf VARCHAR(11) NOT NULL UNIQUE,
 points BIGINT NOT NULL DEFAULT 0 CHECK(points >= 0)
);
CREATE TABLE sales (
 id UUID PRIMARY KEY, request_key UUID NOT NULL UNIQUE, request_hash VARCHAR(64) NOT NULL,
 customer_id UUID REFERENCES customers(id), seller VARCHAR(80) NOT NULL REFERENCES users(username),
 created_at TIMESTAMP WITH TIME ZONE NOT NULL, cancelled_at TIMESTAMP WITH TIME ZONE,
 cancelled_by VARCHAR(80), total NUMERIC(14,2) NOT NULL, cost NUMERIC(14,2) NOT NULL,
 points BIGINT NOT NULL, payment_method VARCHAR(20) NOT NULL,
 CHECK(total > 0), CHECK(cost >= 0)
);
CREATE INDEX sales_created ON sales(created_at);
CREATE TABLE sale_items (
 id UUID PRIMARY KEY, sale_id UUID NOT NULL REFERENCES sales(id), lot_id UUID NOT NULL REFERENCES lots(id),
 product_id UUID NOT NULL REFERENCES products(id), product_name VARCHAR(150) NOT NULL,
 quantity INTEGER NOT NULL CHECK(quantity > 0), unit_price NUMERIC(14,2) NOT NULL, unit_cost NUMERIC(14,2) NOT NULL
);
CREATE TABLE movements (
 id UUID PRIMARY KEY, product_id UUID NOT NULL REFERENCES products(id), lot_id UUID NOT NULL REFERENCES lots(id),
 sale_id UUID REFERENCES sales(id), quantity INTEGER NOT NULL, reason VARCHAR(160) NOT NULL,
 actor VARCHAR(80) NOT NULL, created_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX movements_created ON movements(created_at);
