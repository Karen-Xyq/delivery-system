CREATE TABLE IF NOT EXISTS shop (
  id TEXT PRIMARY KEY, name TEXT NOT NULL, rating REAL NOT NULL, sales INTEGER NOT NULL,
  distance INTEGER NOT NULL, fee INTEGER NOT NULL CHECK(fee >= 0), minimum INTEGER NOT NULL,
  open INTEGER NOT NULL CHECK(open IN (0, 1)), reserve INTEGER NOT NULL CHECK(reserve IN (0, 1)),
  hours TEXT NOT NULL, discount INTEGER NOT NULL, threshold INTEGER NOT NULL,
  category TEXT NOT NULL, image TEXT NOT NULL, address TEXT NOT NULL, description TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS account (
  id TEXT PRIMARY KEY, name TEXT NOT NULL, role TEXT NOT NULL
    CHECK(role IN ('customer', 'merchant', 'rider', 'admin')),
  shop_id TEXT REFERENCES shop(id), active INTEGER NOT NULL CHECK(active IN (0, 1))
);
CREATE TABLE IF NOT EXISTS product (
  id TEXT PRIMARY KEY, shop_id TEXT NOT NULL REFERENCES shop(id), name TEXT NOT NULL,
  price INTEGER NOT NULL CHECK(price >= 0), daily_capacity INTEGER NOT NULL CHECK(daily_capacity >= 0),
  future_capacity INTEGER NOT NULL CHECK(future_capacity >= 0), category TEXT NOT NULL,
  description TEXT NOT NULL, image TEXT NOT NULL, listed INTEGER NOT NULL CHECK(listed IN (0, 1))
);
CREATE TABLE IF NOT EXISTS address_book (
  id TEXT PRIMARY KEY, owner TEXT NOT NULL REFERENCES account(id), name TEXT NOT NULL,
  phone TEXT NOT NULL, detail TEXT NOT NULL, note TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS cart (
  owner TEXT NOT NULL REFERENCES account(id), product_id TEXT NOT NULL REFERENCES product(id),
  quantity INTEGER NOT NULL CHECK(quantity BETWEEN 1 AND 99),
  quoted_price INTEGER NOT NULL CHECK(quoted_price >= 0),
  selected INTEGER NOT NULL CHECK(selected IN (0, 1)), PRIMARY KEY(owner, product_id)
);
CREATE TABLE IF NOT EXISTS favorite (
  owner TEXT NOT NULL REFERENCES account(id), shop_id TEXT NOT NULL REFERENCES shop(id),
  PRIMARY KEY(owner, shop_id)
);
CREATE TABLE IF NOT EXISTS order_header (
  id TEXT PRIMARY KEY, owner TEXT NOT NULL REFERENCES account(id), request_key TEXT NOT NULL,
  created INTEGER NOT NULL, scheduled INTEGER, mode TEXT NOT NULL CHECK(mode IN ('delivery','pickup')),
  note TEXT NOT NULL, total INTEGER NOT NULL CHECK(total >= 0), UNIQUE(owner, request_key)
);
CREATE TABLE IF NOT EXISTS order_address (
  order_id TEXT PRIMARY KEY REFERENCES order_header(id), name TEXT NOT NULL,
  phone TEXT NOT NULL, detail TEXT NOT NULL, note TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS shop_order (
  id TEXT PRIMARY KEY, order_id TEXT NOT NULL REFERENCES order_header(id),
  shop_id TEXT NOT NULL REFERENCES shop(id), shop_name TEXT NOT NULL, goods INTEGER NOT NULL,
  fee INTEGER NOT NULL, discount INTEGER NOT NULL, total INTEGER NOT NULL CHECK(total >= 0),
  status TEXT NOT NULL CHECK(status IN ('UNPAID','AWAITING','PREPARING','READY','ON_ROUTE',
    'DELIVERED','PICKED_UP','COMPLETE','CANCELLED','REJECTED','EXCEPTION')),
  picked_at INTEGER, completed_at INTEGER, prior_status TEXT, reason TEXT NOT NULL DEFAULT '',
  UNIQUE(order_id, shop_id)
);
CREATE TABLE IF NOT EXISTS order_line (
  sub_id TEXT NOT NULL REFERENCES shop_order(id), product_id TEXT NOT NULL REFERENCES product(id),
  name TEXT NOT NULL, price INTEGER NOT NULL CHECK(price >= 0), quantity INTEGER NOT NULL CHECK(quantity > 0),
  image TEXT NOT NULL, description TEXT NOT NULL, PRIMARY KEY(sub_id, product_id)
);
CREATE TABLE IF NOT EXISTS daily_inventory (
  product_id TEXT NOT NULL REFERENCES product(id), service_day TEXT NOT NULL,
  capacity INTEGER NOT NULL CHECK(capacity >= 0), PRIMARY KEY(product_id, service_day)
);
CREATE TABLE IF NOT EXISTS stock_hold (
  sub_id TEXT NOT NULL REFERENCES shop_order(id), product_id TEXT NOT NULL REFERENCES product(id),
  service_day TEXT NOT NULL, quantity INTEGER NOT NULL CHECK(quantity > 0),
  released INTEGER NOT NULL DEFAULT 0 CHECK(released IN (0, 1)), PRIMARY KEY(sub_id, product_id)
);
CREATE INDEX IF NOT EXISTS stock_by_day ON stock_hold(product_id, service_day, released);
CREATE TABLE IF NOT EXISTS payment (
  id TEXT PRIMARY KEY, order_id TEXT NOT NULL REFERENCES order_header(id), amount INTEGER NOT NULL,
  success INTEGER NOT NULL CHECK(success IN (0, 1)), method TEXT NOT NULL, created INTEGER NOT NULL
);
CREATE UNIQUE INDEX IF NOT EXISTS one_success ON payment(order_id) WHERE success = 1;
CREATE TABLE IF NOT EXISTS refund (
  id TEXT PRIMARY KEY, sub_id TEXT NOT NULL UNIQUE REFERENCES shop_order(id),
  payment_id TEXT NOT NULL REFERENCES payment(id), amount INTEGER NOT NULL CHECK(amount >= 0),
  status TEXT NOT NULL CHECK(status IN ('PENDING','FAILED','SUCCESS')), reason TEXT NOT NULL,
  created INTEGER NOT NULL, processed INTEGER
);
CREATE TABLE IF NOT EXISTS delivery_task (
  id TEXT PRIMARY KEY, sub_id TEXT NOT NULL REFERENCES shop_order(id),
  rider TEXT NOT NULL REFERENCES account(id), valid INTEGER NOT NULL CHECK(valid IN (0, 1)),
  created INTEGER NOT NULL, previous TEXT REFERENCES delivery_task(id)
);
CREATE UNIQUE INDEX IF NOT EXISTS one_current_delivery ON delivery_task(sub_id) WHERE valid = 1;
CREATE TABLE IF NOT EXISTS pickup_dispute (
  id TEXT PRIMARY KEY, sub_id TEXT NOT NULL REFERENCES shop_order(id),
  open INTEGER NOT NULL CHECK(open IN (0, 1)), created INTEGER NOT NULL, resolution TEXT
);
CREATE UNIQUE INDEX IF NOT EXISTS one_open_dispute ON pickup_dispute(sub_id) WHERE open = 1;
CREATE TABLE IF NOT EXISTS order_event (
  id INTEGER PRIMARY KEY, sub_id TEXT NOT NULL REFERENCES shop_order(id),
  actor TEXT REFERENCES account(id), status TEXT NOT NULL, reason TEXT NOT NULL, at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS audit (
  id INTEGER PRIMARY KEY, actor TEXT REFERENCES account(id), action TEXT NOT NULL, target TEXT NOT NULL,
  reason TEXT NOT NULL, result TEXT NOT NULL, at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS message (
  id INTEGER PRIMARY KEY, recipient TEXT NOT NULL REFERENCES account(id), text TEXT NOT NULL,
  order_id TEXT REFERENCES order_header(id), at INTEGER NOT NULL,
  is_read INTEGER NOT NULL DEFAULT 0 CHECK(is_read IN (0, 1)), unique_key TEXT,
  UNIQUE(recipient, unique_key)
);
CREATE TABLE IF NOT EXISTS settings (
  id INTEGER PRIMARY KEY CHECK(id = 1), clock_offset INTEGER NOT NULL, revision INTEGER NOT NULL
);
