CREATE TABLE pharmacy_stock_transfers (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    transfer_number VARCHAR(40) NOT NULL UNIQUE,
    source_facility_id UUID NOT NULL REFERENCES facilities(id),
    destination_facility_id UUID NOT NULL REFERENCES facilities(id),
    reason VARCHAR(500) NOT NULL,
    status VARCHAR(30) NOT NULL CHECK (status IN ('PENDING_APPROVAL', 'IN_TRANSIT', 'RECEIVED')),
    initiated_by UUID NOT NULL,
    initiated_by_name VARCHAR(200) NOT NULL,
    initiated_at TIMESTAMPTZ NOT NULL,
    approved_by UUID,
    approved_by_name VARCHAR(200),
    approved_at TIMESTAMPTZ,
    dispatch_transaction_id UUID REFERENCES pharmacy_stock_transactions(id),
    received_by UUID,
    received_by_name VARCHAR(200),
    received_at TIMESTAMPTZ,
    receipt_transaction_id UUID REFERENCES pharmacy_stock_transactions(id),
    damage_transaction_id UUID REFERENCES pharmacy_stock_transactions(id)
);

CREATE TABLE pharmacy_stock_transfer_lines (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    transfer_id UUID NOT NULL REFERENCES pharmacy_stock_transfers(id) ON DELETE CASCADE,
    product_id UUID NOT NULL REFERENCES pharmacy_products(id),
    requested_quantity INTEGER NOT NULL CHECK (requested_quantity > 0),
    UNIQUE (transfer_id, product_id)
);

CREATE TABLE pharmacy_stock_transfer_allocations (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    transfer_line_id UUID NOT NULL REFERENCES pharmacy_stock_transfer_lines(id) ON DELETE CASCADE,
    batch_id UUID NOT NULL REFERENCES pharmacy_batches(id),
    dispatched_quantity INTEGER NOT NULL CHECK (dispatched_quantity > 0),
    received_quantity INTEGER CHECK (received_quantity IS NULL OR received_quantity >= 0),
    damaged_quantity INTEGER CHECK (damaged_quantity IS NULL OR damaged_quantity >= 0),
    variance_note VARCHAR(500),
    UNIQUE (transfer_line_id, batch_id),
    CHECK (received_quantity IS NULL OR received_quantity <= dispatched_quantity),
    CHECK (damaged_quantity IS NULL OR received_quantity IS NOT NULL AND damaged_quantity <= received_quantity)
);

CREATE INDEX idx_stock_transfers_source_created ON pharmacy_stock_transfers(source_facility_id, initiated_at DESC);
CREATE INDEX idx_stock_transfers_destination_created ON pharmacy_stock_transfers(destination_facility_id, initiated_at DESC);
CREATE INDEX idx_stock_transfer_lines_transfer ON pharmacy_stock_transfer_lines(transfer_id);
CREATE INDEX idx_stock_transfer_allocations_line ON pharmacy_stock_transfer_allocations(transfer_line_id);
