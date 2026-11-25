-- Purchase orders become a workflow (Tshwane's Pharmacy > Ordering and
-- Receiving > Purchase Order): Draft -> Pending approval -> Approved -> Posted,
-- or Declined / Cancelled. Delivery status is kept apart for receiving (GRN).
-- Orders made by the Reorder sheet before this become drafts, priced from the
-- catalogue, so they go through approval like any other order.

ALTER TABLE pharmacy_purchase_orders
    ADD COLUMN status            VARCHAR(20)   NOT NULL DEFAULT 'DRAFT',
    ADD COLUMN delivery_status   VARCHAR(20)   NOT NULL DEFAULT 'NOT_DUE',
    ADD COLUMN order_type        VARCHAR(20),
    ADD COLUMN cost_centre_id    UUID          REFERENCES pharmacy_cost_centres (id),
    ADD COLUMN voucher_number    VARCHAR(40),
    ADD COLUMN charges           NUMERIC(14, 2) NOT NULL DEFAULT 0,
    ADD COLUMN notes             VARCHAR(1000),
    ADD COLUMN request_id        UUID,
    ADD COLUMN submitted_at      TIMESTAMPTZ,
    ADD COLUMN approved_by       UUID,
    ADD COLUMN approved_by_name  VARCHAR(200),
    ADD COLUMN approved_at       TIMESTAMPTZ,
    ADD COLUMN posted_by         UUID,
    ADD COLUMN posted_by_name    VARCHAR(200),
    ADD COLUMN posted_at         TIMESTAMPTZ,
    ADD COLUMN supplier_emailed_to VARCHAR(200),
    ADD COLUMN declined_by       UUID,
    ADD COLUMN declined_by_name  VARCHAR(200),
    ADD COLUMN declined_at       TIMESTAMPTZ,
    ADD COLUMN decline_reason    VARCHAR(500),
    ADD COLUMN cancelled_by      UUID,
    ADD COLUMN cancelled_by_name VARCHAR(200),
    ADD COLUMN cancelled_at      TIMESTAMPTZ,
    ADD COLUMN cancel_reason     VARCHAR(500),
    ADD COLUMN updated_at        TIMESTAMPTZ,
    ADD COLUMN version           BIGINT        NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_pharmacy_purchase_orders_status
        CHECK (status IN ('DRAFT', 'PENDING_APPROVAL', 'APPROVED', 'POSTED', 'DECLINED', 'CANCELLED')),
    ADD CONSTRAINT ck_pharmacy_purchase_orders_delivery
        CHECK (delivery_status IN ('NOT_DUE', 'AWAITING', 'PART_RECEIVED', 'RECEIVED', 'CLOSED_SHORT')),
    ADD CONSTRAINT ck_pharmacy_purchase_orders_type
        CHECK (order_type IS NULL OR order_type IN ('DEPOT', 'DDV', 'BUY_OUT')),
    ADD CONSTRAINT ck_pharmacy_purchase_orders_charges CHECK (charges >= 0),
    -- Anything past a draft has been through submission, so it has a type.
    ADD CONSTRAINT ck_pharmacy_purchase_orders_submitted_type
        CHECK (status IN ('DRAFT', 'CANCELLED') OR order_type IS NOT NULL),
    ADD CONSTRAINT ck_pharmacy_purchase_orders_approved_voucher
        CHECK (status NOT IN ('APPROVED', 'POSTED') OR voucher_number IS NOT NULL);

UPDATE pharmacy_purchase_orders SET updated_at = created_at;
ALTER TABLE pharmacy_purchase_orders ALTER COLUMN updated_at SET NOT NULL;

-- One voucher, one order (ignoring case); a cancelled order frees its voucher.
CREATE UNIQUE INDEX uq_pharmacy_purchase_orders_voucher
    ON pharmacy_purchase_orders (lower(voucher_number))
    WHERE voucher_number IS NOT NULL AND status <> 'CANCELLED';
-- A retried "create" with the same request id returns the order it already made.
CREATE UNIQUE INDEX uq_pharmacy_purchase_orders_request ON pharmacy_purchase_orders (request_id)
    WHERE request_id IS NOT NULL;
CREATE INDEX idx_pharmacy_purchase_orders_status ON pharmacy_purchase_orders (facility_id, status, created_at DESC);

ALTER TABLE pharmacy_purchase_order_lines
    ADD COLUMN line_no          INTEGER,
    ADD COLUMN pack_cost        NUMERIC(14, 2) NOT NULL DEFAULT 0,
    ADD COLUMN above_max_reason VARCHAR(300),
    ADD COLUMN approved_packs   INTEGER,
    ADD COLUMN received_units   INTEGER NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_pharmacy_purchase_order_lines_cost CHECK (pack_cost >= 0),
    ADD CONSTRAINT ck_pharmacy_purchase_order_lines_approved
        CHECK (approved_packs IS NULL OR (approved_packs >= 0 AND approved_packs <= packs)),
    ADD CONSTRAINT ck_pharmacy_purchase_order_lines_received CHECK (received_units >= 0),
    ADD CONSTRAINT uq_pharmacy_purchase_order_lines_product UNIQUE (purchase_order_id, product_id);

UPDATE pharmacy_purchase_order_lines l
SET line_no = numbered.n
FROM (SELECT id, ROW_NUMBER() OVER (PARTITION BY purchase_order_id ORDER BY id) AS n
      FROM pharmacy_purchase_order_lines) numbered
WHERE numbered.id = l.id;

UPDATE pharmacy_purchase_order_lines l
SET pack_cost = c.pack_cost
FROM pharmacy_product_catalogue c
WHERE c.product_id = l.product_id AND c.pack_cost IS NOT NULL;

ALTER TABLE pharmacy_purchase_order_lines ALTER COLUMN line_no SET NOT NULL;

-- What happened to an order and who did it, for its history timeline.
CREATE TABLE pharmacy_purchase_order_events (
    id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    purchase_order_id  UUID         NOT NULL REFERENCES pharmacy_purchase_orders (id),
    occurred_at        TIMESTAMPTZ  NOT NULL,
    kind               VARCHAR(20)  NOT NULL,
    actor_name         VARCHAR(200),
    detail             VARCHAR(1000)
);
CREATE INDEX idx_pharmacy_purchase_order_events_order ON pharmacy_purchase_order_events (purchase_order_id, occurred_at);

INSERT INTO pharmacy_purchase_order_events (purchase_order_id, occurred_at, kind, actor_name, detail)
SELECT id, created_at, 'CREATED', created_by_name, 'Made from the Reorder sheet'
FROM pharmacy_purchase_orders;
