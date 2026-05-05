-- ── Sample tenant database (loaded automatically by docker-compose) ────────
-- This gives you a realistic dataset to demo QueryMind against immediately.
-- Run a query like: "Show me the top 5 customers by total revenue"

CREATE TABLE IF NOT EXISTS customers (
    id         SERIAL PRIMARY KEY,
    name       VARCHAR(100) NOT NULL,
    email      VARCHAR(150) NOT NULL UNIQUE,
    country    VARCHAR(50)  NOT NULL DEFAULT 'India',
    created_at TIMESTAMPTZ  DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS products (
    id          SERIAL PRIMARY KEY,
    name        VARCHAR(150) NOT NULL,
    category    VARCHAR(50)  NOT NULL,
    price       NUMERIC(10,2) NOT NULL,
    stock_count INTEGER DEFAULT 0
);

CREATE TABLE IF NOT EXISTS orders (
    id          SERIAL PRIMARY KEY,
    customer_id INTEGER REFERENCES customers(id),
    status      VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    total       NUMERIC(12,2) NOT NULL,
    created_at  TIMESTAMPTZ DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS order_items (
    id         SERIAL PRIMARY KEY,
    order_id   INTEGER REFERENCES orders(id),
    product_id INTEGER REFERENCES products(id),
    quantity   INTEGER NOT NULL,
    unit_price NUMERIC(10,2) NOT NULL
);

-- Seed customers
INSERT INTO customers (name, email, country) VALUES
  ('Reliance Industries Ltd', 'procurement@reliance.com', 'India'),
  ('TCS Enterprise',          'orders@tcs.com',           'India'),
  ('Wipro Procurement',       'supply@wipro.com',         'India'),
  ('Infosys Supplies',        'purchases@infosys.com',    'India'),
  ('HDFC Bank',               'vendor@hdfc.com',          'India'),
  ('Acme Corp',               'buy@acme.com',             'USA'),
  ('Globex Ltd',              'orders@globex.com',        'UK'),
  ('Initech Solutions',       'procurement@initech.com',  'India');

-- Seed products
INSERT INTO products (name, category, price, stock_count) VALUES
  ('Enterprise SaaS License',   'Software',  49999.00, 100),
  ('Cloud Storage 1TB',         'Cloud',      1999.00, 500),
  ('API Access Premium',        'API',        9999.00, 200),
  ('On-Premise Server',         'Hardware', 149999.00,  20),
  ('Support Contract Annual',   'Services',  19999.00,  50),
  ('Data Analytics Module',     'Software',  29999.00,  75),
  ('Security Suite',            'Security',  39999.00,  60),
  ('Mobile SDK License',        'Software',   4999.00, 150);

-- Seed orders and items (last 90 days)
DO $$
DECLARE
  cid INTEGER;
  oid INTEGER;
  pid INTEGER;
  qty INTEGER;
  up  NUMERIC;
BEGIN
  FOR i IN 1..120 LOOP
    cid := (i % 8) + 1;
    INSERT INTO orders (customer_id, status, total, created_at)
    VALUES (cid,
            CASE WHEN i % 7 = 0 THEN 'CANCELLED'
                 WHEN i % 5 = 0 THEN 'PENDING'
                 ELSE 'COMPLETED' END,
            0,
            NOW() - (i * 18 || ' hours')::INTERVAL)
    RETURNING id INTO oid;

    -- Add 1-3 items per order
    FOR j IN 1..(1 + (i % 3)) LOOP
      pid := (j % 8) + 1;
      qty := 1 + (i % 5);
      SELECT price INTO up FROM products WHERE id = pid;
      INSERT INTO order_items (order_id, product_id, quantity, unit_price)
      VALUES (oid, pid, qty, up);
    END LOOP;

    -- Update order total
    UPDATE orders SET total = (
      SELECT SUM(quantity * unit_price) FROM order_items WHERE order_id = oid
    ) WHERE id = oid;
  END LOOP;
END $$;
