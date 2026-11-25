-- Pharmacy > Ordering & Receiving > Requisitions (Tshwane's Requisition,
-- Requisition Fulfillment and Create Issue screens): a demander asks its
-- clinic's store for stock, a pharmacist approves or declines it, and the
-- store issues it, possibly in more than one go, into the demander's own
-- stock location (V84).
--
-- Quantities are in the product's stock unit, the same unit the stock ledger
-- counts in. closed_quantity is what was approved but will never be issued
-- (the rest closed on purpose), so outstanding = approved − issued − closed. unit_cost is the catalogue cost per stock unit when the line was
-- last written, so a requisition's value does not move when prices change.

CREATE SEQUENCE pharmacy_requisition_number_seq;
CREATE SEQUENCE pharmacy_requisition_issue_number_seq;

CREATE TABLE pharmacy_requisitions (
    id                  UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    number              VARCHAR(20)  NOT NULL UNIQUE,
    facility_id         UUID         NOT NULL REFERENCES facilities(id),
    demander_id         UUID         NOT NULL REFERENCES pharmacy_demanders(id),
    store_location_id   UUID         NOT NULL REFERENCES pharmacy_stock_locations(id),
    cost_centre_id      UUID         REFERENCES pharmacy_cost_centres(id),
    priority            VARCHAR(20)  NOT NULL,
    required_by         DATE         NOT NULL,
    off_schedule_reason VARCHAR(500),
    status              VARCHAR(20)  NOT NULL,
    requested_by        UUID         NOT NULL,
    requested_by_name   VARCHAR(200) NOT NULL,
    submitted_at        TIMESTAMPTZ,
    decided_by          UUID,
    decided_by_name     VARCHAR(200),
    decided_at          TIMESTAMPTZ,
    decline_reason      VARCHAR(500),
    closed_by           UUID,
    closed_by_name      VARCHAR(200),
    closed_at           TIMESTAMPTZ,
    close_reason        VARCHAR(500),
    created_at          TIMESTAMPTZ  NOT NULL,
    updated_at          TIMESTAMPTZ  NOT NULL,
    version             BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT pharmacy_requisitions_priority_check CHECK (priority IN ('ROUTINE', 'URGENT', 'EMERGENCY')),
    CONSTRAINT pharmacy_requisitions_status_check CHECK (status IN
        ('DRAFT', 'SUBMITTED', 'APPROVED', 'PART_ISSUED', 'ISSUED', 'DECLINED', 'CANCELLED'))
);
CREATE INDEX idx_pharmacy_requisitions_facility_status ON pharmacy_requisitions (facility_id, status);
CREATE INDEX idx_pharmacy_requisitions_demander ON pharmacy_requisitions (demander_id, submitted_at);

CREATE TABLE pharmacy_requisition_lines (
    id                 UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    requisition_id     UUID          NOT NULL REFERENCES pharmacy_requisitions(id) ON DELETE CASCADE,
    line_no            INTEGER       NOT NULL,
    product_id         UUID          NOT NULL REFERENCES pharmacy_products(id),
    requested_quantity INTEGER       NOT NULL,
    approved_quantity  INTEGER,
    issued_quantity    INTEGER       NOT NULL DEFAULT 0,
    closed_quantity    INTEGER       NOT NULL DEFAULT 0,
    unit_cost          NUMERIC(14,4) NOT NULL DEFAULT 0,
    reason             VARCHAR(300),
    approver_note      VARCHAR(300),
    CONSTRAINT pharmacy_requisition_lines_product_unique UNIQUE (requisition_id, product_id),
    CONSTRAINT pharmacy_requisition_lines_requested_check CHECK (requested_quantity > 0),
    CONSTRAINT pharmacy_requisition_lines_approved_check
        CHECK (approved_quantity IS NULL OR approved_quantity BETWEEN 0 AND requested_quantity),
    CONSTRAINT pharmacy_requisition_lines_issued_check
        CHECK (issued_quantity >= 0 AND closed_quantity >= 0
               AND issued_quantity + closed_quantity <= COALESCE(approved_quantity, 0))
);

-- One issue note: what left the store in one go, by batch. The two ledger
-- transactions move the stock out of the store and into the demander's
-- location.
CREATE TABLE pharmacy_requisition_issues (
    id                       UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    number                   VARCHAR(20)   NOT NULL UNIQUE,
    requisition_id           UUID          NOT NULL REFERENCES pharmacy_requisitions(id),
    store_location_id        UUID          NOT NULL REFERENCES pharmacy_stock_locations(id),
    demander_location_id     UUID          NOT NULL REFERENCES pharmacy_stock_locations(id),
    issued_by                UUID          NOT NULL,
    issued_by_name           VARCHAR(200)  NOT NULL,
    issued_at                TIMESTAMPTZ   NOT NULL,
    collected_by             VARCHAR(200),
    value                    NUMERIC(14,2) NOT NULL,
    dispatch_transaction_id  UUID          NOT NULL REFERENCES pharmacy_stock_transactions(id),
    receipt_transaction_id   UUID          NOT NULL REFERENCES pharmacy_stock_transactions(id),
    idempotency_key          VARCHAR(128)  NOT NULL UNIQUE
);
CREATE INDEX idx_pharmacy_requisition_issues_requisition ON pharmacy_requisition_issues (requisition_id);

CREATE TABLE pharmacy_requisition_issue_lines (
    id                  UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    issue_id            UUID          NOT NULL REFERENCES pharmacy_requisition_issues(id) ON DELETE CASCADE,
    requisition_line_id UUID          NOT NULL REFERENCES pharmacy_requisition_lines(id),
    product_id          UUID          NOT NULL REFERENCES pharmacy_products(id),
    batch_id            UUID          NOT NULL REFERENCES pharmacy_batches(id),
    quantity            INTEGER       NOT NULL CHECK (quantity > 0),
    unit_cost           NUMERIC(14,4) NOT NULL
);

-- The requisition's history panel: who did what, and which emails went out.
-- No clinical text: names, numbers and the reasons staff typed.
CREATE TABLE pharmacy_requisition_events (
    id             UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    requisition_id UUID         NOT NULL REFERENCES pharmacy_requisitions(id) ON DELETE CASCADE,
    occurred_at    TIMESTAMPTZ  NOT NULL,
    kind           VARCHAR(30)  NOT NULL,
    actor_name     VARCHAR(200),
    detail         VARCHAR(500)
);
CREATE INDEX idx_pharmacy_requisition_events_requisition ON pharmacy_requisition_events (requisition_id, occurred_at);
