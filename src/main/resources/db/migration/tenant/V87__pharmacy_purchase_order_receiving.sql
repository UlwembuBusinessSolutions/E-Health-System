-- Receiving against a purchase order (GRN). A GRN is an ordinary stock
-- receipt linked to the order and its lines, so posting, batches, rejected
-- units, cold chain, serials and reversal all work as they do on the Receive
-- screen. GRNs are numbered GRN-000123; direct receipts stay RCV-000123.

ALTER TABLE pharmacy_receipts
    ADD COLUMN purchase_order_id UUID REFERENCES pharmacy_purchase_orders (id),
    ADD COLUMN checked_by_name   VARCHAR(200);

CREATE INDEX idx_pharmacy_receipts_purchase_order ON pharmacy_receipts (purchase_order_id)
    WHERE purchase_order_id IS NOT NULL;

ALTER TABLE pharmacy_receipt_lines
    ADD COLUMN purchase_order_line_id UUID REFERENCES pharmacy_purchase_order_lines (id),
    ADD COLUMN invoice_pack_cost      NUMERIC(12, 2),
    ADD CONSTRAINT ck_pharmacy_receipt_lines_invoice_cost CHECK (invoice_pack_cost IS NULL OR invoice_pack_cost >= 0);

CREATE INDEX idx_pharmacy_receipt_lines_po_line ON pharmacy_receipt_lines (purchase_order_line_id)
    WHERE purchase_order_line_id IS NOT NULL;

-- Closing an order short: the supplier won't deliver the rest.
ALTER TABLE pharmacy_purchase_orders
    ADD COLUMN closed_short_by      UUID,
    ADD COLUMN closed_short_by_name VARCHAR(200),
    ADD COLUMN closed_short_at      TIMESTAMPTZ,
    ADD COLUMN close_short_reason   VARCHAR(500),
    ADD CONSTRAINT ck_pharmacy_purchase_orders_closed_short
        CHECK (closed_short_at IS NULL OR close_short_reason IS NOT NULL);

CREATE SEQUENCE pharmacy_grn_number_seq START 1;
