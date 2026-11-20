CREATE TABLE shop_settings (
 id INTEGER PRIMARY KEY CHECK(id=1), initialized BOOLEAN NOT NULL DEFAULT FALSE, points_rate NUMERIC(8,2) NOT NULL DEFAULT 1,
 points_valid_days INTEGER NOT NULL DEFAULT 365, expiry_notice_days INTEGER NOT NULL DEFAULT 30,
 alert_days VARCHAR(100) NOT NULL DEFAULT '90,60,30', allow_promo_points BOOLEAN NOT NULL DEFAULT TRUE,
 stack_promotions BOOLEAN NOT NULL DEFAULT FALSE, points_basis VARCHAR(10) NOT NULL DEFAULT 'NET',
 max_discount_pct NUMERIC(5,2) NOT NULL DEFAULT 20, min_margin_pct NUMERIC(5,2) NOT NULL DEFAULT 0,
 referral_points BIGINT NOT NULL DEFAULT 0, referral_min_purchase NUMERIC(12,2) NOT NULL DEFAULT 50,
 review_days INTEGER NOT NULL DEFAULT 7, inactive_days INTEGER NOT NULL DEFAULT 60
);
INSERT INTO shop_settings(id) VALUES(1);
CREATE TABLE suppliers(id UUID PRIMARY KEY,name VARCHAR(150) NOT NULL,lead_days INTEGER NOT NULL CHECK(lead_days>=0));
ALTER TABLE products ADD COLUMN category VARCHAR(100) NOT NULL DEFAULT 'Suplementos';
ALTER TABLE products ADD COLUMN flavor VARCHAR(100) NOT NULL DEFAULT '';
ALTER TABLE products ADD COLUMN weight_label VARCHAR(60) NOT NULL DEFAULT '';
ALTER TABLE products ADD COLUMN presentation VARCHAR(100) NOT NULL DEFAULT '';
ALTER TABLE products ADD COLUMN barcode VARCHAR(80) UNIQUE;
ALTER TABLE products ADD COLUMN supplier_id UUID REFERENCES suppliers(id);
ALTER TABLE products ADD COLUMN lead_days INTEGER NOT NULL DEFAULT 7;
ALTER TABLE products ADD COLUMN points_rate NUMERIC(8,2);
ALTER TABLE products ADD COLUMN promo_price NUMERIC(14,2);
ALTER TABLE products ADD COLUMN kind VARCHAR(10) NOT NULL DEFAULT 'SINGLE';
ALTER TABLE products ADD COLUMN active BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE lots ADD COLUMN supplier_id UUID REFERENCES suppliers(id);
CREATE TABLE kit_items(kit_id UUID NOT NULL REFERENCES products(id),product_id UUID NOT NULL REFERENCES products(id),quantity INTEGER NOT NULL CHECK(quantity>0),PRIMARY KEY(kit_id,product_id),CHECK(kit_id<>product_id));
CREATE TABLE category_rules(category VARCHAR(100) PRIMARY KEY,points_rate NUMERIC(8,2) NOT NULL);
ALTER TABLE customers ADD COLUMN card_token VARCHAR(64) UNIQUE;
ALTER TABLE customers ADD COLUMN contact VARCHAR(160) NOT NULL DEFAULT '';
ALTER TABLE customers ADD COLUMN contact_consent BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE customers ADD COLUMN consent_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE customers ADD COLUMN referrer_id UUID REFERENCES customers(id);
ALTER TABLE customers ADD COLUMN points_debt BIGINT NOT NULL DEFAULT 0 CHECK(points_debt>=0);
CREATE TABLE rewards(id UUID PRIMARY KEY,name VARCHAR(150) NOT NULL,kind VARCHAR(10) NOT NULL,points_cost BIGINT NOT NULL CHECK(points_cost>0),discount_value NUMERIC(12,2),product_id UUID REFERENCES products(id),min_spend NUMERIC(12,2) NOT NULL DEFAULT 0,active BOOLEAN NOT NULL DEFAULT TRUE);
CREATE TABLE campaigns(id UUID PRIMARY KEY,product_id UUID NOT NULL REFERENCES products(id),name VARCHAR(150) NOT NULL,multiplier NUMERIC(6,2) NOT NULL,starts_on DATE NOT NULL,ends_on DATE NOT NULL,min_margin_pct NUMERIC(5,2) NOT NULL,active BOOLEAN NOT NULL DEFAULT TRUE);
CREATE TABLE cash_sessions(id UUID PRIMARY KEY,owner VARCHAR(80) NOT NULL REFERENCES users(username),active_owner VARCHAR(80) UNIQUE,opened_at TIMESTAMP WITH TIME ZONE NOT NULL,closed_at TIMESTAMP WITH TIME ZONE,opening_cash NUMERIC(14,2) NOT NULL,counted_cash NUMERIC(14,2),expected_cash NUMERIC(14,2),difference NUMERIC(14,2));
ALTER TABLE sales ADD COLUMN gross_total NUMERIC(14,2) NOT NULL DEFAULT 0;
ALTER TABLE sales ADD COLUMN discount_total NUMERIC(14,2) NOT NULL DEFAULT 0;
ALTER TABLE sales ADD COLUMN refunded_total NUMERIC(14,2) NOT NULL DEFAULT 0;
ALTER TABLE sales ADD COLUMN points_reversed BIGINT NOT NULL DEFAULT 0;
ALTER TABLE sales ADD COLUMN cash_session_id UUID REFERENCES cash_sessions(id);
UPDATE sales SET gross_total=total;
CREATE TABLE sale_lines(id UUID PRIMARY KEY,sale_id UUID NOT NULL REFERENCES sales(id),product_id UUID NOT NULL REFERENCES products(id),name VARCHAR(150) NOT NULL,variant VARCHAR(120) NOT NULL,quantity INTEGER NOT NULL CHECK(quantity>0),returned_quantity INTEGER NOT NULL DEFAULT 0,unit_price NUMERIC(14,2) NOT NULL,gross_total NUMERIC(14,2) NOT NULL,discount_total NUMERIC(14,2) NOT NULL DEFAULT 0,net_total NUMERIC(14,2) NOT NULL,refunded_total NUMERIC(14,2) NOT NULL DEFAULT 0,points BIGINT NOT NULL DEFAULT 0,points_reversed BIGINT NOT NULL DEFAULT 0,is_reward BOOLEAN NOT NULL DEFAULT FALSE,CHECK(returned_quantity>=0 AND returned_quantity<=quantity));
ALTER TABLE sale_items ADD COLUMN line_id UUID REFERENCES sale_lines(id);
ALTER TABLE sale_items ADD COLUMN returned_quantity INTEGER NOT NULL DEFAULT 0;
-- A legacy allocation becomes a commercial line; its historical lot and costs remain untouched.
INSERT INTO sale_lines(id,sale_id,product_id,name,variant,quantity,unit_price,gross_total,net_total,returned_quantity)
 SELECT i.id,i.sale_id,i.product_id,i.product_name,p.variant,i.quantity,i.unit_price,i.quantity*i.unit_price,i.quantity*i.unit_price,CASE WHEN s.cancelled_at IS NULL THEN 0 ELSE i.quantity END FROM sale_items i JOIN products p ON p.id=i.product_id JOIN sales s ON s.id=i.sale_id;
UPDATE sale_lines SET points=(SELECT FLOOR(s.points*sale_lines.gross_total/s.total) FROM sales s WHERE s.id=sale_lines.sale_id);
UPDATE sale_lines SET points=points+(SELECT s.points-(SELECT SUM(l.points) FROM sale_lines l WHERE l.sale_id=s.id) FROM sales s WHERE s.id=sale_lines.sale_id) WHERE id=(SELECT l.id FROM sale_lines l WHERE l.sale_id=sale_lines.sale_id ORDER BY l.id LIMIT 1);
UPDATE sale_items SET line_id=id;
UPDATE sale_items SET returned_quantity=quantity WHERE sale_id IN(SELECT id FROM sales WHERE cancelled_at IS NOT NULL);
CREATE TABLE redemptions(id UUID PRIMARY KEY,sale_id UUID NOT NULL UNIQUE REFERENCES sales(id),customer_id UUID NOT NULL REFERENCES customers(id),reward_id UUID NOT NULL REFERENCES rewards(id),kind VARCHAR(10) NOT NULL,points BIGINT NOT NULL,restored_points BIGINT NOT NULL DEFAULT 0,discount_value NUMERIC(14,2) NOT NULL,eligible_gross NUMERIC(14,2) NOT NULL,min_spend NUMERIC(14,2) NOT NULL);
CREATE TABLE point_grants(id UUID PRIMARY KEY,customer_id UUID NOT NULL REFERENCES customers(id),sale_id UUID REFERENCES sales(id),kind VARCHAR(20) NOT NULL,amount BIGINT NOT NULL,remaining BIGINT NOT NULL,expired BIGINT NOT NULL DEFAULT 0,revoked BIGINT NOT NULL DEFAULT 0,revoked_expired BIGINT NOT NULL DEFAULT 0,expires_on DATE NOT NULL,created_at TIMESTAMP WITH TIME ZONE NOT NULL,CHECK(remaining>=0));
CREATE INDEX point_grants_customer ON point_grants(customer_id,expires_on);
CREATE TABLE point_spends(id UUID PRIMARY KEY,redemption_id UUID NOT NULL REFERENCES redemptions(id),grant_id UUID NOT NULL REFERENCES point_grants(id),amount BIGINT NOT NULL,restored BIGINT NOT NULL DEFAULT 0);
CREATE TABLE loyalty_entries(id UUID PRIMARY KEY,customer_id UUID NOT NULL REFERENCES customers(id),sale_id UUID REFERENCES sales(id),kind VARCHAR(20) NOT NULL,amount BIGINT NOT NULL,description VARCHAR(200) NOT NULL,actor VARCHAR(80) NOT NULL,created_at TIMESTAMP WITH TIME ZONE NOT NULL);
-- Preserve balances from v1. Legacy expiration starts on migration day.
INSERT INTO point_grants(id,customer_id,sale_id,kind,amount,remaining,expires_on,created_at) SELECT id,customer_id,id,'EARN',points,points,CURRENT_DATE+365,created_at FROM sales WHERE customer_id IS NOT NULL AND cancelled_at IS NULL AND points>0;
INSERT INTO point_grants(id,customer_id,kind,amount,remaining,expires_on,created_at) SELECT c.id,c.id,'LEGACY',c.points-COALESCE((SELECT SUM(g.remaining) FROM point_grants g WHERE g.customer_id=c.id),0),c.points-COALESCE((SELECT SUM(g.remaining) FROM point_grants g WHERE g.customer_id=c.id),0),CURRENT_DATE+365,CURRENT_TIMESTAMP FROM customers c WHERE c.points>COALESCE((SELECT SUM(g.remaining) FROM point_grants g WHERE g.customer_id=c.id),0);
INSERT INTO loyalty_entries(id,customer_id,kind,amount,description,actor,created_at) SELECT id,id,'LEGACY',points,'Saldo migrado da versão inicial','migration',CURRENT_TIMESTAMP FROM customers WHERE points>0;
CREATE TABLE referral_awards(id UUID PRIMARY KEY,referred_id UUID NOT NULL REFERENCES customers(id),referrer_id UUID NOT NULL REFERENCES customers(id),sale_id UUID NOT NULL REFERENCES sales(id),points BIGINT NOT NULL,min_purchase NUMERIC(14,2) NOT NULL,reversed_at TIMESTAMP WITH TIME ZONE);
CREATE TABLE returns(id UUID PRIMARY KEY,request_key UUID NOT NULL UNIQUE,request_hash VARCHAR(64) NOT NULL,sale_id UUID NOT NULL REFERENCES sales(id),reason VARCHAR(160) NOT NULL,restock BOOLEAN NOT NULL,refund NUMERIC(14,2) NOT NULL,actor VARCHAR(80) NOT NULL,created_at TIMESTAMP WITH TIME ZONE NOT NULL);
CREATE TABLE return_lines(id UUID PRIMARY KEY,return_id UUID NOT NULL REFERENCES returns(id),line_id UUID NOT NULL REFERENCES sale_lines(id),quantity INTEGER NOT NULL,refund NUMERIC(14,2) NOT NULL,loss_cost NUMERIC(14,2) NOT NULL DEFAULT 0,lost_units INTEGER NOT NULL DEFAULT 0);
CREATE TABLE cash_transactions(id UUID PRIMARY KEY,session_id UUID NOT NULL REFERENCES cash_sessions(id),sale_id UUID NOT NULL REFERENCES sales(id),return_id UUID REFERENCES returns(id),payment_method VARCHAR(20) NOT NULL,amount NUMERIC(14,2) NOT NULL,created_at TIMESTAMP WITH TIME ZONE NOT NULL);
ALTER TABLE movements ADD COLUMN kind VARCHAR(20) NOT NULL DEFAULT 'LEGACY';
ALTER TABLE movements ADD COLUMN unit_cost NUMERIC(14,2) NOT NULL DEFAULT 0;
UPDATE movements SET unit_cost=(SELECT unit_cost FROM lots WHERE lots.id=movements.lot_id);
CREATE TABLE audit_log(id UUID PRIMARY KEY,entity VARCHAR(40) NOT NULL,entity_id VARCHAR(100) NOT NULL,action VARCHAR(40) NOT NULL,description VARCHAR(500) NOT NULL,actor VARCHAR(80) NOT NULL,created_at TIMESTAMP WITH TIME ZONE NOT NULL);
